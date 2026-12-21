package dev.adaptiveres;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.adaptiveres.config.AdaptiveResConfig;
import dev.adaptiveres.core.FrameClock;
import dev.adaptiveres.core.ScaleController;
import dev.adaptiveres.render.DynamicResolution;
import dev.adaptiveres.render.ScaledPipelines;
import dev.adaptiveres.vulkan.VkGpuTimer;
import dev.adaptiveres.vulkan.VulkanBridge;
import org.jspecify.annotations.Nullable;
import org.lwjgl.vulkan.VK10;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Entry point shared by the Fabric and NeoForge builds. All frame hooks run on the render thread.
 *
 * <p>Frame flow:</p>
 * <ol>
 *   <li>{@link #onFrameStart}: close the CPU measurement of the previous frame, collect finished GPU
 *   timestamps and let the {@link ScaleController} pick the scale for this frame.</li>
 *   <li>{@link #onGameRenderBegin}/{@link #onGameRenderEnd}: bracket the frame's GPU work with timestamps.</li>
 *   <li>{@link #onWorldBegin}/{@link #onWorldEnd}: render the 3D world into the scaled corner, then blit it up.</li>
 * </ol>
 */
public final class AdaptiveRes {
    public static final String MOD_ID = "adaptiveres";
    public static final Logger LOGGER = LoggerFactory.getLogger("AdaptiveRes");

    private static AdaptiveResConfig config = new AdaptiveResConfig();
    private static ScaleController controller = new ScaleController(config.toSettings());
    private static final FrameClock CLOCK = new FrameClock();

    private static @Nullable VkGpuTimer gpuTimer;
    private static boolean gpuTimerUnsupported;
    private static boolean levelRenderedThisFrame;
    private static boolean levelRenderedLastFrame;
    private static boolean warnedNoScaledPipelines;

    private AdaptiveRes() {
    }

    /** Called once by the loader entry point. */
    public static void init(Path configDir) {
        config = AdaptiveResConfig.load(configDir.resolve(MOD_ID + ".json"), LOGGER::warn);
        controller = new ScaleController(config.toSettings());
        LOGGER.info("Adaptive Resolution loaded: target {} FPS, steps {}%", config.targetFps, config.resolutionSteps);
    }

    public static AdaptiveResConfig config() {
        return config;
    }

    public static ScaleController controller() {
        return controller;
    }

    /** Applies edited settings immediately (without writing them to disk). */
    public static void applyConfig() {
        config.sanitize();
        controller.setSettings(config.toSettings());
    }

    /** Applies edited settings and writes them to {@code config/adaptiveres.json}. */
    public static void saveConfig() {
        applyConfig();
        config.save(LOGGER::warn);
    }

    public static boolean gpuTimingAvailable() {
        return gpuTimer != null;
    }

    // ---- CPU timing ---------------------------------------------------------------------------------

    public static void onFrameStart() {
        long now = System.nanoTime();
        boolean measured = CLOCK.beginFrame(now);
        double gpuMs = Double.NaN;
        if (gpuTimer != null) {
            gpuTimer.poll();
            gpuMs = gpuTimer.takeFreshGpuMs();
        }
        // Menus without a world tell us nothing about 3D rendering cost.
        if (measured && levelRenderedLastFrame) {
            controller.update(gpuMs, CLOCK.cpuMs(), CLOCK.frameMs(), now);
        }
        levelRenderedLastFrame = levelRenderedThisFrame;
        levelRenderedThisFrame = false;
    }

    /** Start of a call that blocks on the GPU, vsync or the frame limiter (not CPU work). */
    public static void beginWait() {
        CLOCK.beginWait(System.nanoTime());
    }

    public static void endWait() {
        CLOCK.endWait(System.nanoTime());
    }

    // ---- GPU timing ---------------------------------------------------------------------------------

    public static void onGameRenderBegin() {
        VulkanDevice device = VulkanBridge.device();
        if (device == null) {
            return;
        }
        if (gpuTimer == null && !gpuTimerUnsupported) {
            gpuTimer = VkGpuTimer.create(device.vkDevice());
            if (gpuTimer == null) {
                gpuTimerUnsupported = true;
                LOGGER.warn("GPU does not support timestamp queries on the graphics queue; GPU-bottleneck check falls back to frame time");
            } else {
                LOGGER.info("GPU frame timing enabled (Vulkan timestamp queries)");
            }
        }
        if (gpuTimer != null) {
            gpuTimer.begin(VulkanBridge.frameCommandBuffer(device));
        }
    }

    public static void onGameRenderEnd() {
        VulkanDevice device = VulkanBridge.device();
        if (device != null && gpuTimer != null) {
            gpuTimer.end(VulkanBridge.frameCommandBuffer(device));
        }
    }

    // ---- World phase --------------------------------------------------------------------------------

    public static void onWorldBegin(RenderTarget mainTarget) {
        levelRenderedThisFrame = true;
        DynamicResolution.beginWorld(mainTarget, controller.scale());
        if (DynamicResolution.isWorldPhase() && ScaledPipelines.count() == 0 && !warnedNoScaledPipelines) {
            warnedNoScaledPipelines = true;
            LOGGER.warn("No full-screen pipelines were adapted for scaled rendering; sky/outline/post effects may look offset");
        }
    }

    public static void onWorldEnd(RenderTarget mainTarget) {
        DynamicResolution.endWorld(mainTarget);
    }

    /** Called right before Minecraft destroys the Vulkan device. */
    public static void onDeviceClose(VulkanDevice device) {
        VK10.vkDeviceWaitIdle(device.vkDevice());
        DynamicResolution.releaseResources();
        if (gpuTimer != null) {
            gpuTimer.destroy();
            gpuTimer = null;
        }
    }
}
