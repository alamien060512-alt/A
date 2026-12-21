package dev.adaptiveres.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import dev.adaptiveres.render.ScaledPipelines;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;
import java.util.HashMap;

/** Pushes the UV-scale constant right before every draw that uses one of our full-screen shaders. */
@Mixin(FrontendRenderPass.class)
public abstract class FrontendRenderPassMixin {
    @Shadow private @Nullable FrontendRenderPipeline boundPipeline;
    @Shadow @Final protected HashMap<String, Object> uniforms;

    @Inject(method = "validateDraw", at = @At("HEAD"))
    private void adaptiveres$pushUvScale(Collection<String> dynamicUniforms, boolean dynamicVertexBuffer, boolean indexed, CallbackInfo ci) {
        FrontendRenderPipeline pipeline = boundPipeline;
        if (pipeline != null && ScaledPipelines.isScaled(pipeline.name(), pipeline.pushConstantSize())) {
            ScaledPipelines.pushUvScale((RenderPass) (Object) this, uniforms, pipeline.uniformIndices()::containsKey);
        }
    }
}
