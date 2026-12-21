package dev.adaptiveres.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.adaptiveres.AdaptiveRes;
import dev.adaptiveres.render.DynamicResolution;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Splits {@code GameRenderer.render()} into the scaled world phase (level + entity outline + post
 * effects) and the native-resolution GUI phase, and brackets the frame's GPU work with timestamps.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow @Final private RenderTarget mainRenderTarget;

    @Inject(method = "render", at = @At("HEAD"))
    private void adaptiveres$gpuBegin(CallbackInfo ci) {
        AdaptiveRes.onGameRenderBegin();
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void adaptiveres$gpuEnd(CallbackInfo ci) {
        AdaptiveRes.onGameRenderEnd();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel()V"))
    private void adaptiveres$worldBegin(CallbackInfo ci) {
        AdaptiveRes.onWorldBegin(mainRenderTarget);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;applyPostEffects()V", shift = At.Shift.AFTER))
    private void adaptiveres$worldEnd(CallbackInfo ci) {
        AdaptiveRes.onWorldEnd(mainRenderTarget);
    }

    /** The automatic world-icon screenshot reads the target mid-world; only take it at full resolution. */
    @WrapOperation(method = "render", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;tryTakeScreenshotIfNeeded()V"))
    private void adaptiveres$deferWorldIcon(GameRenderer renderer, Operation<Void> original) {
        if (!DynamicResolution.isWorldPhase()) {
            original.call(renderer);
        }
    }
}
