package dev.adaptiveres.core;

/**
 * Measures CPU time per frame on the render thread.
 *
 * <p>CPU time = wall time between two frames minus the time the render thread spent blocked on
 * things that are not CPU work: acquiring the swapchain image, waiting for in-flight submits,
 * presenting (vsync) and the frame rate limiter. When the GPU is the bottleneck these waits grow,
 * so the remaining time is a good estimate of how long the CPU side of a frame really takes.</p>
 */
public final class FrameClock {
    private long lastFrameStart = -1;
    private long waitNanos;
    private long waitStart = -1;
    private double lastFrameMs = Double.NaN;
    private double lastCpuMs = Double.NaN;

    /** Call at the start of every frame. Returns true when a full previous frame was measured. */
    public boolean beginFrame(long now) {
        boolean measured = false;
        if (lastFrameStart >= 0) {
            long frame = now - lastFrameStart;
            long cpu = Math.max(0, frame - waitNanos);
            lastFrameMs = frame / 1_000_000.0;
            lastCpuMs = cpu / 1_000_000.0;
            measured = true;
        }
        lastFrameStart = now;
        waitNanos = 0;
        waitStart = -1;
        return measured;
    }

    public void beginWait(long now) {
        waitStart = now;
    }

    public void endWait(long now) {
        if (waitStart >= 0) {
            waitNanos += now - waitStart;
            waitStart = -1;
        }
    }

    public double frameMs() {
        return lastFrameMs;
    }

    public double cpuMs() {
        return lastCpuMs;
    }
}
