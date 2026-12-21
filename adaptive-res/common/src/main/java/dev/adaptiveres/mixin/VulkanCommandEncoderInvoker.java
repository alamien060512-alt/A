package dev.adaptiveres.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Gives access to the primary command buffer the backend is recording the current frame into. */
@Mixin(VulkanCommandEncoder.class)
public interface VulkanCommandEncoderInvoker {
    @Invoker("commandBuffer")
    VkCommandBuffer adaptiveres$commandBuffer();
}
