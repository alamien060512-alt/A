package dev.adaptiveres.vulkan;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.adaptiveres.mixin.FrontendGpuDeviceAccessor;
import dev.adaptiveres.mixin.VulkanCommandEncoderInvoker;
import org.jspecify.annotations.Nullable;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * Finds the raw Vulkan objects behind Minecraft's built-in Vulkan backend ("renderpearl").
 * Everything in this mod that touches Vulkan goes through here, and everything is a no-op when the
 * game runs on the OpenGL backend.
 */
public final class VulkanBridge {
    private VulkanBridge() {
    }

    /** The backend device if the game is running on Vulkan, otherwise null. */
    public static @Nullable VulkanDevice device() {
        GpuDevice device = RenderSystem.tryGetDevice();
        if (device instanceof FrontendGpuDeviceAccessor frontend && frontend.adaptiveres$backend() instanceof VulkanDevice vulkan) {
            return vulkan;
        }
        return null;
    }

    public static boolean isVulkan() {
        return device() != null;
    }

    /**
     * The primary command buffer the backend is currently recording the frame into. Must only be used
     * on the render thread and outside of a render pass (the backend starts one lazily if needed).
     */
    public static VkCommandBuffer frameCommandBuffer(VulkanDevice device) {
        return ((VulkanCommandEncoderInvoker) device.createCommandEncoder()).adaptiveres$commandBuffer();
    }
}
