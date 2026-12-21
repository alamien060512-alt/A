package dev.adaptiveres.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import dev.adaptiveres.render.DynamicResolution;
import dev.adaptiveres.render.ScaledRenderPass;
import dev.adaptiveres.render.VkDynamicState;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the scaled dynamic viewport and scissor to world-phase render passes on window-sized
 * attachments. Coordinates the game passes in (always full resolution) are mapped into the corner.
 */
@Mixin(VulkanRenderPass.class)
public abstract class VulkanRenderPassMixin implements ScaledRenderPass {
    @Shadow @Final private VkCommandBuffer commandBuffer;
    @Shadow @Final private RenderPass.RenderArea renderArea;
    @Shadow @Final private int outputWidth;
    @Shadow @Final private int outputHeight;

    @Unique private boolean adaptiveres$scaled;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void adaptiveres$applyScaledViewport(CallbackInfo ci) {
        if (DynamicResolution.shouldScale(outputWidth, outputHeight)) {
            adaptiveres$scaled = true;
            VkDynamicState.setViewport(commandBuffer, 0, 0, DynamicResolution.scaledWidth(), DynamicResolution.scaledHeight());
            // renderArea was already scaled by VulkanCommandEncoderMixin.
            VkDynamicState.setScissor(commandBuffer, renderArea.x(), renderArea.y(), renderArea.width(), renderArea.height());
        }
    }

    @Inject(method = "enableScissor", at = @At("HEAD"), cancellable = true)
    private void adaptiveres$scaleScissor(int x, int y, int width, int height, CallbackInfo ci) {
        if (adaptiveres$scaled) {
            int[] r = DynamicResolution.scaleRect(x, y, width, height);
            VkDynamicState.setScissor(commandBuffer, r[0], r[1], r[2], r[3]);
            ci.cancel();
        }
    }

    @Inject(method = "disableScissor", at = @At("HEAD"), cancellable = true)
    private void adaptiveres$resetScissor(CallbackInfo ci) {
        if (adaptiveres$scaled) {
            VkDynamicState.setScissor(commandBuffer, renderArea.x(), renderArea.y(), renderArea.width(), renderArea.height());
            ci.cancel();
        }
    }

    @Override
    public boolean adaptiveres$isScaled() {
        return adaptiveres$scaled;
    }

    @Override
    public VkCommandBuffer adaptiveres$commandBuffer() {
        return commandBuffer;
    }
}
