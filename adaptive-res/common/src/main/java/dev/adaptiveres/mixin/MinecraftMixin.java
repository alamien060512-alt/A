package dev.adaptiveres.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuSurface;
import dev.adaptiveres.AdaptiveRes;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Frame boundaries and CPU-time accounting. Every call in {@code renderFrame} that blocks on the GPU,
 * the swapchain or the frame limiter is timed as "waiting", so CPU time = frame time - waiting.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "renderFrame", at = @At("HEAD"))
    private void adaptiveres$frameStart(boolean advanceGameTime, CallbackInfo ci) {
        AdaptiveRes.onFrameStart();
    }

    @WrapOperation(method = "renderFrame", require = 0,
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V"))
    private void adaptiveres$timeAcquire(GpuSurface surface, Operation<Void> original) {
        AdaptiveRes.beginWait();
        try {
            original.call(surface);
        } finally {
            AdaptiveRes.endWait();
        }
    }

    @WrapOperation(method = "renderFrame", require = 0,
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V"))
    private void adaptiveres$timePresent(GpuSurface surface, Operation<Void> original) {
        AdaptiveRes.beginWait();
        try {
            original.call(surface);
        } finally {
            AdaptiveRes.endWait();
        }
    }

    @WrapOperation(method = "renderFrame", require = 0,
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;submit()V"))
    private void adaptiveres$timeSubmit(CommandEncoder encoder, Operation<Void> original) {
        // submit() blocks when too many frames are in flight, i.e. when the GPU is behind.
        AdaptiveRes.beginWait();
        try {
            original.call(encoder);
        } finally {
            AdaptiveRes.endWait();
        }
    }

    @WrapOperation(method = "renderFrame", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V"))
    private void adaptiveres$timeLimiter(int fps, Operation<Void> original) {
        AdaptiveRes.beginWait();
        try {
            original.call(fps);
        } finally {
            AdaptiveRes.endWait();
        }
    }
}
