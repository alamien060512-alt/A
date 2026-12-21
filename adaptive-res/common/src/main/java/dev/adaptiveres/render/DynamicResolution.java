package dev.adaptiveres.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;
import dev.adaptiveres.vulkan.VulkanBridge;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkImageBlit;
import org.lwjgl.vulkan.VkImageCopy;
import org.lwjgl.vulkan.VkImageSubresourceLayers;
import org.lwjgl.vulkan.VkMemoryBarrier;

import static org.lwjgl.vulkan.VK10.*;

/**
 * Per-frame dynamic resolution state, render thread only.
 *
 * <p>The main render target (and every other window-sized target) is never resized when the scale
 * changes. Instead, while the 3D world is drawn, every render pass whose attachments are window-sized
 * gets its {@code renderArea}, dynamic viewport and dynamic scissor shrunk into the top-left
 * {@code scaledW × scaledH} corner of the image. After the world (including post effects) is done,
 * {@link #endWorld} blits that corner up to the full image with {@code vkCmdBlitImage} +
 * {@code VK_FILTER_LINEAR}, and the HUD/menus are then drawn on top at native resolution.</p>
 *
 * <p>Because no image, framebuffer or swapchain is ever recreated, changing the scale costs nothing:
 * no hitch, no pipeline/shader-pack reload, no VRAM churn.</p>
 */
public final class DynamicResolution {
    private static boolean worldPhase;
    private static int fullW;
    private static int fullH;
    private static int scaledW;
    private static int scaledH;
    private static float uvScaleX = 1f;
    private static float uvScaleY = 1f;
    private static double appliedScale = 1.0;

    /** Persistent full-size upscale target, only recreated when the window size or format changes. */
    private static @Nullable GpuTexture scratch;

    private DynamicResolution() {
    }

    /** Starts the world phase. Called right before {@code GameRenderer.renderLevel()}. */
    public static void beginWorld(RenderTarget target, double scale) {
        worldPhase = false;
        appliedScale = 1.0;
        int w = target.width;
        int h = target.height;
        if (scale >= 0.999 || w <= 0 || h <= 0 || target.getColorTexture() == null || !VulkanBridge.isVulkan()) {
            return;
        }
        int sw = Math.max(1, Math.min(w, (int) Math.round(w * scale)));
        int sh = Math.max(1, Math.min(h, (int) Math.round(h * scale)));
        if (sw == w && sh == h) {
            return;
        }
        fullW = w;
        fullH = h;
        scaledW = sw;
        scaledH = sh;
        uvScaleX = sw / (float) w;
        uvScaleY = sh / (float) h;
        appliedScale = scale;
        worldPhase = true;
    }

    /** Ends the world phase and upscales the rendered corner. Called after post effects, before the GUI. */
    public static void endWorld(RenderTarget target) {
        if (!worldPhase) {
            return;
        }
        worldPhase = false;
        VulkanDevice device = VulkanBridge.device();
        GpuTexture color = target.getColorTexture();
        if (device == null || color == null || target.width != fullW || target.height != fullH) {
            return;
        }
        upscaleCorner(device, color);
    }

    private static void upscaleCorner(VulkanDevice device, GpuTexture color) {
        GpuTexture tmp = ensureScratch(color.getFormat(), fullW, fullH);
        long mainImage = ((VulkanGpuTexture) color).vkImage();
        long tmpImage = ((VulkanGpuTexture) tmp).vkImage();
        VkCommandBuffer cmd = VulkanBridge.frameCommandBuffer(device);

        // Minecraft's Vulkan backend keeps all textures in VK_IMAGE_LAYOUT_GENERAL, which is valid for
        // transfer source and destination, so only memory dependencies are needed here.
        try (MemoryStack stack = MemoryStack.stackPush()) {
            barrier(stack, cmd, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_ACCESS_MEMORY_WRITE_BIT,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT);

            VkImageSubresourceLayers layers = VkImageSubresourceLayers.calloc(stack)
                    .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).mipLevel(0).baseArrayLayer(0).layerCount(1);

            // 1) Scale the active corner up to the full scratch image with bilinear filtering.
            VkImageBlit.Buffer blit = VkImageBlit.calloc(1, stack);
            blit.srcSubresource(layers).dstSubresource(layers);
            blit.srcOffsets(0).set(0, 0, 0);
            blit.srcOffsets(1).set(scaledW, scaledH, 1);
            blit.dstOffsets(0).set(0, 0, 0);
            blit.dstOffsets(1).set(fullW, fullH, 1);
            vkCmdBlitImage(cmd, mainImage, VK_IMAGE_LAYOUT_GENERAL, tmpImage, VK_IMAGE_LAYOUT_GENERAL, blit, VK_FILTER_LINEAR);

            barrier(stack, cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT);

            // 2) Copy the full-resolution result back into the main target, where the HUD is drawn next
            //    and from which the game blits to the swapchain. (Source and destination regions of a
            //    blit on the same image must not overlap, hence the round trip through the scratch image.)
            VkImageCopy.Buffer copy = VkImageCopy.calloc(1, stack);
            copy.srcSubresource(layers).dstSubresource(layers);
            copy.srcOffset().set(0, 0, 0);
            copy.dstOffset().set(0, 0, 0);
            copy.extent().set(fullW, fullH, 1);
            vkCmdCopyImage(cmd, tmpImage, VK_IMAGE_LAYOUT_GENERAL, mainImage, VK_IMAGE_LAYOUT_GENERAL, copy);

            barrier(stack, cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT,
                    VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT);
        }
    }

    private static void barrier(MemoryStack stack, VkCommandBuffer cmd, int srcStage, int srcAccess, int dstStage, int dstAccess) {
        VkMemoryBarrier.Buffer memoryBarrier = VkMemoryBarrier.calloc(1, stack)
                .sType$Default()
                .srcAccessMask(srcAccess)
                .dstAccessMask(dstAccess);
        vkCmdPipelineBarrier(cmd, srcStage, dstStage, 0, memoryBarrier, null, null);
    }

    private static GpuTexture ensureScratch(GpuFormat format, int width, int height) {
        GpuTexture current = scratch;
        if (current != null && !current.isClosed() && current.getWidth(0) == width && current.getHeight(0) == height
                && current.getFormat() == format) {
            return current;
        }
        if (current != null && !current.isClosed()) {
            current.close();
        }
        scratch = RenderSystem.getDevice().createTexture(
                "adaptiveres upscale", GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST, format, width, height, 1, 1);
        return scratch;
    }

    /** Frees GPU resources. Called before the Vulkan device is destroyed. */
    public static void releaseResources() {
        worldPhase = false;
        if (scratch != null && !scratch.isClosed()) {
            scratch.close();
        }
        scratch = null;
    }

    // ---- Queries used by the render pass mixins ------------------------------------------------------

    public static boolean isWorldPhase() {
        return worldPhase;
    }

    /** True if a render pass with attachments of this size must be drawn into the scaled corner. */
    public static boolean shouldScale(int attachmentWidth, int attachmentHeight) {
        return worldPhase && attachmentWidth == fullW && attachmentHeight == fullH;
    }

    /**
     * Maps a full-resolution rectangle into the scaled corner. Rounds outwards so adjacent rectangles
     * still cover every pixel, and never returns an empty rectangle (Vulkan forbids zero-sized viewports).
     */
    public static int[] scaleRect(int x, int y, int width, int height) {
        int x0 = (int) Math.floor(x * (double) uvScaleX);
        int y0 = (int) Math.floor(y * (double) uvScaleY);
        int x1 = (int) Math.ceil((x + width) * (double) uvScaleX);
        int y1 = (int) Math.ceil((y + height) * (double) uvScaleY);
        x0 = clamp(x0, 0, scaledW - 1);
        y0 = clamp(y0, 0, scaledH - 1);
        x1 = clamp(x1, x0 + 1, scaledW);
        y1 = clamp(y1, y0 + 1, scaledH);
        return new int[]{x0, y0, x1 - x0, y1 - y0};
    }

    /**
     * UV scale for full-screen passes that sample a texture of the given size with normalised
     * coordinates. Window-sized textures only contain valid pixels in the scaled corner during the
     * world phase, so their UVs must be squeezed into that corner too.
     */
    public static boolean samplesScaledTexture(int textureWidth, int textureHeight) {
        return worldPhase && textureWidth == fullW && textureHeight == fullH;
    }

    public static float uvScaleX() {
        return uvScaleX;
    }

    public static float uvScaleY() {
        return uvScaleY;
    }

    public static int scaledWidth() {
        return scaledW;
    }

    public static int scaledHeight() {
        return scaledH;
    }

    /** Scale actually used for the last rendered world frame (1.0 when not scaling). */
    public static double appliedScale() {
        return appliedScale;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
