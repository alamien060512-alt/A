package dev.adaptiveres.render;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkRect2D;
import org.lwjgl.vulkan.VkViewport;

import static org.lwjgl.vulkan.VK10.vkCmdSetScissor;
import static org.lwjgl.vulkan.VK10.vkCmdSetViewport;

/** Raw dynamic viewport / scissor commands (both are dynamic state in every Minecraft pipeline). */
public final class VkDynamicState {
    private VkDynamicState() {
    }

    public static void setViewport(VkCommandBuffer cmd, int x, int y, int width, int height) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkViewport.Buffer viewport = VkViewport.calloc(1, stack)
                    .x(x).y(y).width(width).height(height).minDepth(0f).maxDepth(1f);
            vkCmdSetViewport(cmd, 0, viewport);
        }
    }

    public static void setScissor(VkCommandBuffer cmd, int x, int y, int width, int height) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRect2D.Buffer scissor = VkRect2D.calloc(1, stack);
            scissor.offset().set(x, y);
            scissor.extent().set(width, height);
            vkCmdSetScissor(cmd, 0, scissor);
        }
    }
}
