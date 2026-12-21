package dev.adaptiveres.render;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import dev.adaptiveres.AdaptiveRes;
import dev.adaptiveres.mc.VanillaShaders;
import dev.adaptiveres.vulkan.VulkanBridge;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Full-screen passes (sky blit, entity outline, post-effect chains...) sample their input with
 * normalised UVs in [0, 1]. While the world renders into the top-left corner of window-sized targets,
 * those UVs have to be squeezed into the same corner. We swap the vanilla full-screen vertex shader for
 * an identical copy that multiplies the UV by a {@code vec2} push constant, and push that constant right
 * before every draw with such a pipeline: {@code (scaledW/W, scaledH/H)} when the bound input is a
 * window-sized texture during the world phase, {@code (1, 1)} otherwise (so menus, blur etc. are unchanged).
 */
public final class ScaledPipelines {
    public static final int PUSH_CONSTANT_SIZE = 8;

    private static final Set<String> SCALED_PIPELINES = ConcurrentHashMap.newKeySet();
    private static final Map<Identifier, Identifier> VERTEX_REMAP = Map.of(
            VanillaShaders.FULLSCREEN_VERTEX, Identifier.fromNamespaceAndPath(AdaptiveRes.MOD_ID, "core/scaled_fullscreen"),
            VanillaShaders.ROTSCALE_VERTEX, Identifier.fromNamespaceAndPath(AdaptiveRes.MOD_ID, "post/scaled_rotscale")
    );

    private ScaledPipelines() {
    }

    /** Replacement vertex shader for a pipeline being built, or null to leave it alone. */
    public static @Nullable Identifier replacementVertexShader(@Nullable Identifier vertexShader, int pushConstantSize) {
        if (vertexShader == null || pushConstantSize != 0 || !VulkanBridge.isVulkan()) {
            return null;
        }
        return VERTEX_REMAP.get(vertexShader);
    }

    public static void markScaled(String pipelineName) {
        SCALED_PIPELINES.add(pipelineName);
    }

    public static boolean isScaled(String pipelineName, int pushConstantSize) {
        return pushConstantSize == PUSH_CONSTANT_SIZE && SCALED_PIPELINES.contains(pipelineName);
    }

    public static int count() {
        return SCALED_PIPELINES.size();
    }

    /** Pushes the UV scale for the next draw, based on what the pass currently has bound. */
    public static void pushUvScale(RenderPass pass, Map<String, Object> boundUniforms, Predicate<String> usedByPipeline) {
        float sx = 1f;
        float sy = 1f;
        if (DynamicResolution.isWorldPhase()) {
            for (Map.Entry<String, Object> entry : boundUniforms.entrySet()) {
                if (!usedByPipeline.test(entry.getKey())) {
                    continue; // left over from an earlier pipeline in the same pass
                }
                Object value = entry.getValue();
                GpuTextureView view = value instanceof TextureViewAndSampler pair ? pair.view()
                        : value instanceof GpuTextureView v ? v : null;
                if (view != null && DynamicResolution.samplesScaledTexture(view.getWidth(0), view.getHeight(0))) {
                    sx = DynamicResolution.uvScaleX();
                    sy = DynamicResolution.uvScaleY();
                    break;
                }
            }
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(PUSH_CONSTANT_SIZE);
            data.putFloat(0, sx).putFloat(4, sy);
            pass.pushConstants(data);
        }
    }
}
