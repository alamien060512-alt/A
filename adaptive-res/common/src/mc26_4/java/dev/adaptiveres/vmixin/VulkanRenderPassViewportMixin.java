package dev.adaptiveres.vmixin;

import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import dev.adaptiveres.render.DynamicResolution;
import dev.adaptiveres.render.ScaledRenderPass;
import dev.adaptiveres.render.VkDynamicState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 26.4 added {@code RenderPass.setViewport}; map explicit viewports into the scaled corner too. */
@Mixin(VulkanRenderPass.class)
public abstract class VulkanRenderPassViewportMixin {
    @Inject(method = "setViewport", at = @At("HEAD"), cancellable = true)
    private void adaptiveres$scaleViewport(int x, int y, int width, int height, CallbackInfo ci) {
        ScaledRenderPass pass = (ScaledRenderPass) this;
        if (pass.adaptiveres$isScaled()) {
            int[] r = DynamicResolution.scaleRect(x, y, width, height);
            VkDynamicState.setViewport(pass.adaptiveres$commandBuffer(), r[0], r[1], r[2], r[3]);
            ci.cancel();
        }
    }
}
