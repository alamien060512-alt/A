package dev.adaptiveres.render;

import org.lwjgl.vulkan.VkCommandBuffer;

/** Implemented by {@code VulkanRenderPass} through VulkanRenderPassMixin. */
public interface ScaledRenderPass {
    boolean adaptiveres$isScaled();

    VkCommandBuffer adaptiveres$commandBuffer();
}
