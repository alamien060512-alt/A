package dev.adaptiveres.core;

import java.util.Arrays;

/**
 * Decides which resolution step to render the 3D world at.
 *
 * <p>Pure logic, no Minecraft or Vulkan types, so it can be unit tested. It is fed one sample per
 * rendered frame (GPU ms from timestamp queries, CPU ms, total frame ms) and answers with a step
 * index into a fixed list of scales (e.g. 100% / 85% / 70%).</p>
 *
 * <ul>
 *   <li><b>Bottleneck check:</b> with the GPU check enabled the controller only lowers resolution when the
 *   GPU frame time is clearly longer than the CPU frame time. If the CPU is the limiter, resolution is
 *   left alone (and recovers back towards 100%), because a blurrier image would not buy any FPS.</li>
 *   <li><b>Fast drop:</b> once the GPU misses the frame budget for {@code dropDelay}, the controller jumps
 *   straight to the first step that is predicted to fit the budget (GPU cost scales with pixel count).</li>
 *   <li><b>Slow recovery:</b> stepping back up requires {@code recoveryDelay} of continuous headroom, where
 *   the predicted GPU time at the next higher step must stay under {@code headroom × budget}. This
 *   hysteresis prevents sharp/blurry flicker.</li>
 *   <li><b>Settle time:</b> right after a change, timestamp results still describe the old resolution, so no
 *   decisions are made for a short while.</li>
 * </ul>
 */
public final class ScaleController {
    /** Exponential moving average factor per frame. */
    static final double EMA_ALPHA = 0.2;
    /** Frame time must exceed the budget by this factor before we consider it a miss (noise tolerance). */
    static final double DROP_TOLERANCE = 1.03;
    /** GPU time must exceed CPU time by this factor to count as GPU-bound (and vice versa). */
    static final double BOUND_MARGIN = 1.08;
    /** When CPU-bound, step up while the GPU would still finish this much earlier than the CPU. */
    static final double CPU_BOUND_GPU_SLACK = 0.92;
    /** Ignore samples for this long after a scale change (results in flight still use the old size). */
    static final long SETTLE_NANOS = 300_000_000L;

    public record Settings(
            boolean enabled,
            double targetFps,
            int[] stepsPercent,
            long dropDelayNanos,
            long recoveryDelayNanos,
            boolean gpuBottleneckCheck,
            double recoveryHeadroom
    ) {
        public Settings {
            if (stepsPercent.length == 0) {
                stepsPercent = new int[]{100};
            }
            stepsPercent = stepsPercent.clone();
        }
    }

    private Settings settings;
    private int stepIndex;
    private double gpuEma = Double.NaN;
    private double cpuEma = Double.NaN;
    private double frameEma = Double.NaN;
    private long overBudgetSince = -1;
    private long headroomSince = -1;
    private long settleUntil;
    private Limiter limiter = Limiter.UNKNOWN;

    public ScaleController(Settings settings) {
        this.settings = settings;
    }

    public synchronized void setSettings(Settings newSettings) {
        double oldScale = scale();
        this.settings = newSettings;
        // Keep the closest step at or above the current scale so a settings change never makes things blurrier.
        int[] steps = newSettings.stepsPercent();
        int best = 0;
        for (int i = 0; i < steps.length; i++) {
            if (steps[i] / 100.0 >= oldScale - 1e-6) {
                best = i;
            }
        }
        this.stepIndex = newSettings.enabled() ? best : 0;
        resetTimers();
    }

    public synchronized Settings settings() {
        return settings;
    }

    /**
     * Feeds one frame worth of measurements.
     *
     * @param gpuMs   GPU time of a recent frame in milliseconds, or NaN if unavailable
     * @param cpuMs   CPU time of the last frame (frame time minus time blocked on the GPU, vsync or the limiter)
     * @param frameMs wall time between the last two frames
     * @param nowNanos monotonic timestamp
     */
    public synchronized void update(double gpuMs, double cpuMs, double frameMs, long nowNanos) {
        boolean gpuAvailable = !Double.isNaN(gpuMs) && gpuMs > 0;
        if (gpuAvailable) {
            gpuEma = ema(gpuEma, gpuMs);
        }
        if (!Double.isNaN(cpuMs) && cpuMs >= 0) {
            cpuEma = ema(cpuEma, cpuMs);
        }
        if (!Double.isNaN(frameMs) && frameMs > 0) {
            frameEma = ema(frameEma, frameMs);
        }
        limiter = classify();

        if (!settings.enabled()) {
            stepIndex = 0;
            resetTimers();
            return;
        }
        if (nowNanos < settleUntil) {
            return;
        }

        double budget = 1000.0 / Math.max(1.0, settings.targetFps());
        boolean useGpuTime = settings.gpuBottleneckCheck() && !Double.isNaN(gpuEma);
        double measure = useGpuTime ? gpuEma : frameEma;
        if (Double.isNaN(measure)) {
            return;
        }
        // Without GPU timings (or with the check disabled) we behave like a classic dynamic-resolution mod.
        boolean mayDrop = !useGpuTime || limiter == Limiter.GPU;

        if (mayDrop && measure > budget * DROP_TOLERANCE) {
            headroomSince = -1;
            if (overBudgetSince < 0) {
                overBudgetSince = nowNanos;
            }
            if (nowNanos - overBudgetSince >= settings.dropDelayNanos() && stepIndex < lastIndex()) {
                applyStep(pickDropTarget(measure, budget), nowNanos);
            }
            return;
        }
        overBudgetSince = -1;

        if (stepIndex == 0) {
            headroomSince = -1;
            return;
        }
        int up = stepIndex - 1;
        double ratio = area(up) / area(stepIndex);
        double predicted = measure * ratio;
        boolean fitsBudget = predicted <= budget * settings.recoveryHeadroom();
        // CPU-bound: a higher resolution is free as long as the GPU stays faster than the CPU.
        boolean gpuHidden = useGpuTime && limiter == Limiter.CPU && gpuEma * ratio <= cpuEma * CPU_BOUND_GPU_SLACK;
        if (fitsBudget || gpuHidden) {
            if (headroomSince < 0) {
                headroomSince = nowNanos;
            }
            if (nowNanos - headroomSince >= settings.recoveryDelayNanos()) {
                applyStep(up, nowNanos);
            }
        } else {
            headroomSince = -1;
        }
    }

    private int pickDropTarget(double measure, double budget) {
        double current = area(stepIndex);
        for (int i = stepIndex + 1; i <= lastIndex(); i++) {
            if (measure * area(i) / current <= budget) {
                return i;
            }
        }
        return lastIndex();
    }

    private void applyStep(int newIndex, long nowNanos) {
        if (newIndex == stepIndex) {
            return;
        }
        double ratio = area(newIndex) / area(stepIndex);
        if (!Double.isNaN(gpuEma)) {
            gpuEma *= ratio; // best guess until fresh timestamps arrive
        }
        stepIndex = newIndex;
        settleUntil = nowNanos + SETTLE_NANOS;
        resetTimers();
    }

    private Limiter classify() {
        if (Double.isNaN(gpuEma) || Double.isNaN(cpuEma)) {
            return Limiter.UNKNOWN;
        }
        if (gpuEma > cpuEma * BOUND_MARGIN) {
            return Limiter.GPU;
        }
        if (cpuEma > gpuEma * BOUND_MARGIN) {
            return Limiter.CPU;
        }
        return Limiter.BALANCED;
    }

    private void resetTimers() {
        overBudgetSince = -1;
        headroomSince = -1;
    }

    private static double ema(double current, double sample) {
        return Double.isNaN(current) ? sample : current + (sample - current) * EMA_ALPHA;
    }

    private int lastIndex() {
        return settings.stepsPercent().length - 1;
    }

    private double area(int index) {
        double s = settings.stepsPercent()[index] / 100.0;
        return s * s;
    }

    public synchronized double scale() {
        if (!settings.enabled()) {
            return 1.0;
        }
        return settings.stepsPercent()[Math.min(stepIndex, lastIndex())] / 100.0;
    }

    public synchronized int stepIndex() {
        return stepIndex;
    }

    public synchronized Limiter limiter() {
        return limiter;
    }

    public synchronized double gpuMs() {
        return gpuEma;
    }

    public synchronized double cpuMs() {
        return cpuEma;
    }

    public synchronized double frameMs() {
        return frameEma;
    }

    @Override
    public synchronized String toString() {
        return "ScaleController{step=" + stepIndex + " of " + Arrays.toString(settings.stepsPercent())
                + ", gpu=" + gpuEma + ", cpu=" + cpuEma + ", limiter=" + limiter + '}';
    }
}
