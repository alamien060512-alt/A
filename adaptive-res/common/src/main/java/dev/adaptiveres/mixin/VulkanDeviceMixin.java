package dev.adaptiveres.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.adaptiveres.AdaptiveRes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Releases our query pool and upscale image before the device goes away. */
@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceMixin {
    @Inject(method = "close", at = @At("HEAD"))
    private void adaptiveres$release(CallbackInfo ci) {
        AdaptiveRes.onDeviceClose((VulkanDevice) (Object) this);
    }
}
