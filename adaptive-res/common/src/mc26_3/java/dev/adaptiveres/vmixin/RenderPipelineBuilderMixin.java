package dev.adaptiveres.vmixin;

import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.adaptiveres.render.ScaledPipelines;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Optional;

/**
 * Swaps the vanilla full-screen vertex shaders for copies that scale their UVs by a push constant,
 * and declares the push constant range on the pipeline. See {@link ScaledPipelines}.
 */
@Mixin(RenderPipeline.Builder.class)
public abstract class RenderPipelineBuilderMixin {
    @Shadow @Final private Map<ShaderType, Identifier> shaders;
    @Shadow private Optional<Identifier> location;
    @Shadow private int pushConstantSize;

    @Inject(method = "build", at = @At("HEAD"))
    private void adaptiveres$useScaledFullscreenShader(CallbackInfoReturnable<RenderPipeline> cir) {
        Identifier replacement = ScaledPipelines.replacementVertexShader(shaders.get(ShaderType.VERTEX), pushConstantSize);
        if (replacement != null && location.isPresent()) {
            shaders.put(ShaderType.VERTEX, replacement);
            pushConstantSize = ScaledPipelines.PUSH_CONSTANT_SIZE;
            ScaledPipelines.markScaled(location.get().toString());
        }
    }
}
