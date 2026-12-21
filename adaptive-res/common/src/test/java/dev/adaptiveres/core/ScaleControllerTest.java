package dev.adaptiveres.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives the controller with a simple GPU model: the GPU time of a frame is the scene's cost at 100%
 * multiplied by the rendered pixel share (scale²), which is what lowering the resolution buys.
 */
class ScaleControllerTest {
    private static final long MS = 1_000_000L;
    private static final double BUDGET_60 = 1000.0 / 60;

    private long now;

    private static ScaleController controller(boolean gpuCheck) {
        return new ScaleController(new ScaleController.Settings(
                true, 60, new int[]{100, 85, 70}, 300 * MS, 3000 * MS, gpuCheck, 0.85));
    }

    /** Simulates frames for {@code durationMs}: gpuAtFull = GPU ms at 100%, cpu = CPU ms per frame. */
    private void run(ScaleController c, long durationMs, double gpuAtFull, double cpu) {
        for (long elapsed = 0; elapsed < durationMs; ) {
            double s = c.scale();
            double gpu = gpuAtFull * s * s;
            double frame = Math.max(Math.max(gpu, cpu), BUDGET_60); // vsync'd at 60 Hz
            c.update(gpu, cpu, frame, now);
            now += (long) (frame * MS);
            elapsed += (long) frame;
        }
    }

    @Test
    void staysAtFullResolutionWithHeadroom() {
        ScaleController c = controller(true);
        run(c, 5000, 8, 6);
        assertEquals(1.0, c.scale());
    }

    @Test
    void dropsQuicklyWhenGpuBound() {
        ScaleController c = controller(true);
        run(c, 200, 20, 5);
        assertEquals(1.0, c.scale(), "waits for the drop delay");
        run(c, 300, 20, 5);
        // 20 ms * 0.85² = 14.45 ms fits the 16.7 ms budget, so one step is enough.
        assertEquals(0.85, c.scale(), 1e-9);
    }

    @Test
    void jumpsStraightToTheStepThatFits() {
        ScaleController c = controller(true);
        // 30 ms: 85% -> 21.7 ms (too slow), 70% -> 14.7 ms (fits): no intermediate stop.
        run(c, 600, 30, 5);
        assertEquals(0.70, c.scale(), 1e-9);
    }

    @Test
    void neverDropsWhenCpuBound() {
        ScaleController c = controller(true);
        // 40 FPS because of the CPU (25 ms); the GPU only needs 10 ms.
        run(c, 10_000, 10, 25);
        assertEquals(Limiter.CPU, c.limiter());
        assertEquals(1.0, c.scale());
    }

    @Test
    void withoutGpuCheckDropsOnFrameTime() {
        ScaleController c = controller(false);
        run(c, 1000, 10, 25);
        assertTrue(c.scale() < 1.0, "classic behaviour: any missed frame time lowers resolution");
    }

    @Test
    void doesNotFlickerAtTheEdge() {
        ScaleController c = controller(true);
        run(c, 1000, 20, 5);
        assertEquals(0.85, c.scale(), 1e-9);
        // Stepping back up would predict 20 ms again (over budget), so the scale must stay put.
        double changes = 0;
        double last = c.scale();
        for (int i = 0; i < 200; i++) {
            run(c, 100, 20, 5);
            if (c.scale() != last) {
                changes++;
                last = c.scale();
            }
        }
        assertEquals(0, changes);
        assertEquals(0.85, c.scale(), 1e-9);
    }

    @Test
    void recoversOnlyAfterSteadyHeadroom() {
        ScaleController c = controller(true);
        run(c, 1000, 20, 5);
        assertEquals(0.85, c.scale(), 1e-9);
        // The heavy scene is gone: 9 ms at 100% fits comfortably.
        run(c, 2500, 9, 5);
        assertEquals(0.85, c.scale(), 1e-9, "must not recover before the recovery delay");
        run(c, 1500, 9, 5);
        assertEquals(1.0, c.scale());
    }

    @Test
    void cpuBoundFrameRecoversToFullResolution() {
        ScaleController c = controller(true);
        run(c, 1000, 30, 5);
        assertEquals(0.70, c.scale(), 1e-9);
        // Now the CPU is the problem (30 ms) and the GPU is light: sharpening costs no FPS.
        run(c, 15_000, 12, 30);
        assertEquals(Limiter.CPU, c.limiter());
        assertEquals(1.0, c.scale());
    }

    @Test
    void disabledAlwaysFullResolution() {
        ScaleController c = new ScaleController(new ScaleController.Settings(
                false, 60, new int[]{100, 85, 70}, 0, 1000 * MS, true, 0.85));
        run(c, 2000, 40, 5);
        assertEquals(1.0, c.scale());
    }

    @Test
    void ignoresMissingGpuSamples() {
        ScaleController c = controller(true);
        for (int i = 0; i < 200; i++) {
            double s = c.scale();
            c.update(i % 3 == 0 ? 20 * s * s : Double.NaN, 5, 20, now);
            now += 16 * MS;
        }
        assertEquals(0.85, c.scale(), 1e-9);
    }

    @Test
    void settingsChangeNeverMakesItBlurrier() {
        ScaleController c = controller(true);
        run(c, 1000, 20, 5);
        assertEquals(0.85, c.scale(), 1e-9);
        c.setSettings(new ScaleController.Settings(true, 60, new int[]{100, 90, 80, 50}, 300 * MS, 3000 * MS, true, 0.85));
        assertEquals(0.90, c.scale(), 1e-9);
    }
}
