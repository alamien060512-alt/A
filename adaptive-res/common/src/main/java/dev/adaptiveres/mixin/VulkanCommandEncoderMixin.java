package dev.adaptiveres.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import dev.adaptiveres.render.DynamicResolution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Shrinks {@code VkRenderPassBeginInfo::renderArea} (or the dynamic-rendering equivalent) into the
 * scaled corner for window-sized passes during the world phase, so loads, clears and stores only
 * touch the pixels that are actually rendered.
 */
@Mixin(VulkanCommandEncoder.class)
public abstract class VulkanCommandEncoderMixin {
    @WrapOperation(
            method = "createRenderPass",
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;renderArea()Lcom/mojang/renderpearl/api/commands/RenderPass$RenderArea;")
    )
    private RenderPass.RenderArea adaptiveres$scaleRenderArea(
            RenderPassDescriptor descriptor, Operation<RenderPass.RenderArea> original,
            @Local(ordinal = 0) int attachmentWidth, @Local(ordinal = 1) int attachmentHeight
    ) {
        RenderPass.RenderArea area = original.call(descriptor);
        if (!DynamicResolution.shouldScale(attachmentWidth, attachmentHeight)) {
            return area;
        }
        int[] r = DynamicResolution.scaleRect(area.x(), area.y(), area.width(), area.height());
        return new RenderPass.RenderArea(r[0], r[1], r[2], r[3]);
    }
}
