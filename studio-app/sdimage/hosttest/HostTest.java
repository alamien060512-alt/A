import app.kiln.sd.SdNative;
import java.io.File;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Loads a real image model, makes pictures, stops one mid-way, and writes PNG-ready PPMs. */
public class HostTest {
    static int failures = 0;
    static void check(boolean ok, String what) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) failures++; }

    static void writePpm(byte[] rgb, int w, int h, Path out) throws Exception {
        byte[] head = ("P6\n" + w + " " + h + "\n255\n").getBytes();
        byte[] all = new byte[head.length + rgb.length];
        System.arraycopy(head, 0, all, 0, head.length); System.arraycopy(rgb, 0, all, head.length, rgb.length);
        Files.write(out, all);
    }

    /** Mean and spread of the pixels: a picture, not blank or pure noise. */
    static double[] stats(byte[] rgb) {
        double sum = 0, sq = 0; int n = rgb.length;
        for (byte b : rgb) { int v = b & 255; sum += v; sq += (double) v * v; }
        double mean = sum / n; return new double[]{mean, Math.sqrt(Math.max(0, sq / n - mean * mean))};
    }

    public static void main(String[] a) throws Exception {
        String dir = a[0];
        String model = a[1];
        int size = a.length > 2 ? Integer.parseInt(a[2]) : 256;
        int steps = a.length > 3 ? Integer.parseInt(a[3]) : 1;
        System.load(dir + "/libkiln_sd.so");
        SdNative n = new SdNative();
        System.out.println("system_info: " + n.nativeInit());

        long bad = n.nativeLoad(dir + "/does-not-exist.gguf", 4, true);
        check(bad == 0 && !n.nativeLastError().isEmpty(), "a missing model fails cleanly: " + n.nativeLastError().trim());

        long t0 = System.nanoTime();
        long h = n.nativeLoad(model, Runtime.getRuntime().availableProcessors(), true);
        check(h != 0, "model loads (" + (System.nanoTime() - t0) / 1_000_000 + " ms) " + (h == 0 ? n.nativeLastError() : ""));
        if (h == 0) { System.out.println(n.nativeLog()); System.exit(1); }

        AtomicInteger seen = new AtomicInteger(); AtomicInteger total = new AtomicInteger();
        t0 = System.nanoTime();
        byte[] rgb = n.nativeGenerate(h, "a photo of a red apple on a wooden table, soft light", "", size, size, steps, 1.0f, 42, -1,
            (s, st, sec) -> { seen.set(s); total.set(st); });
        long ms = (System.nanoTime() - t0) / 1_000_000;
        check(rgb != null && rgb.length == size * size * 3, "makes a " + size + "x" + size + " picture in " + ms + " ms" + (rgb == null ? " " + n.nativeLastError() : ""));
        if (rgb != null) {
            double[] st = stats(rgb);
            check(st[1] > 12, String.format("picture has real content (mean %.0f, spread %.0f)", st[0], st[1]));
            writePpm(rgb, size, size, Paths.get(dir, "apple.ppm"));
        }
        check(seen.get() >= 1, "progress reported (last " + seen.get() + "/" + total.get() + "; the VAE decode reports too)");

        // Same seed, same picture.
        byte[] again = n.nativeGenerate(h, "a photo of a red apple on a wooden table, soft light", "", size, size, steps, 1.0f, 42, -1, null);
        check(again != null && java.util.Arrays.equals(rgb, again), "same seed gives the same picture");
        byte[] other = n.nativeGenerate(h, "a photo of a red apple on a wooden table, soft light", "", size, size, steps, 1.0f, 7, -1, null);
        check(other != null && !java.util.Arrays.equals(rgb, other), "a different seed gives a different picture");

        // Stop in the middle of a longer run, then reload and keep working.
        final int longSteps = Math.max(steps, 4);
        Thread stopper = new Thread(() -> { try { Thread.sleep(150); } catch (Exception e) {} });
        byte[] stopped = n.nativeGenerate(h, "a cat", "", size, size, longSteps, 1.0f, 1, -1, (s, st, sec) -> { if (s >= 1) n.nativeRequestStop(); });
        check(stopped == null && n.nativeLastError().equals("stopped"), "Stop ends generation early (" + n.nativeLastError() + ")");
        n.nativeUnload(h);
        h = n.nativeLoad(model, Runtime.getRuntime().availableProcessors(), true);
        byte[] after = h == 0 ? null : n.nativeGenerate(h, "a blue house", "", size, size, steps, 1.0f, 3, -1, null);
        check(after != null && after.length == size * size * 3, "a fresh model works after a stop");
        if (h != 0) n.nativeUnload(h);

        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
