package dev.adaptiveres.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.adaptiveres.core.ScaleController;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;

/**
 * User settings, stored as {@code config/adaptiveres.json}. Loaded at startup, saved whenever the
 * config screen closes. Unknown or out-of-range values are clamped back into range on load.
 */
public final class AdaptiveResConfig {
    public static final int MIN_FPS = 20;
    public static final int MAX_FPS = 360;
    public static final int MIN_STEP = 25;
    public static final int MAX_STEPS = 8;
    public static final List<Integer> DEFAULT_STEPS = List.of(100, 85, 70);

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Master switch for dynamic scaling. When off, the world always renders at 100%. */
    public boolean enabled = true;
    /** FPS the controller tries to hold. The GPU frame budget is 1000 / targetFps ms. */
    public int targetFps = 60;
    /** Allowed render scales in percent. Always contains 100 and is sorted from sharpest to blurriest. */
    public List<Integer> resolutionSteps = new ArrayList<>(DEFAULT_STEPS);
    /** How long the GPU must miss the budget before resolution drops (ms). Kept short so drops are quick. */
    public int dropDelayMs = 300;
    /** How long there must be steady headroom before stepping back up one level (ms). */
    public int recoveryDelayMs = 3000;
    /** Only lower resolution when GPU timestamps show the GPU is the bottleneck. */
    public boolean gpuBottleneckCheck = true;
    /** Predicted GPU time at the next sharper step must be below this fraction of the budget to step up. */
    public double recoveryHeadroom = 0.85;
    /** Show the compact debug overlay (scale %, GPU ms, CPU ms, limiter). */
    public boolean debugOverlay = false;

    private transient Path path;

    public static AdaptiveResConfig load(Path file, Consumer<String> warn) {
        AdaptiveResConfig config = null;
        if (Files.isRegularFile(file)) {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                config = GSON.fromJson(reader, AdaptiveResConfig.class);
            } catch (IOException | JsonParseException e) {
                warn.accept("Could not read " + file + ", using defaults: " + e.getMessage());
            }
        }
        if (config == null) {
            config = new AdaptiveResConfig();
        }
        config.path = file;
        config.sanitize();
        config.save(warn); // write back defaults / normalised values
        return config;
    }

    public void save(Consumer<String> warn) {
        if (path == null) {
            return;
        }
        sanitize();
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
            try {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicNotSupported) {
                Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            warn.accept("Could not save " + path + ": " + e.getMessage());
        }
    }

    public void sanitize() {
        targetFps = clamp(targetFps, MIN_FPS, MAX_FPS);
        resolutionSteps = normaliseSteps(resolutionSteps);
        dropDelayMs = clamp(dropDelayMs, 0, 10_000);
        recoveryDelayMs = clamp(recoveryDelayMs, 250, 60_000);
        if (Double.isNaN(recoveryHeadroom)) {
            recoveryHeadroom = 0.85;
        }
        recoveryHeadroom = Math.max(0.5, Math.min(1.0, recoveryHeadroom));
    }

    /** Dedupes, clamps to [25, 100], always includes 100, sorts descending, caps the count. */
    public static List<Integer> normaliseSteps(List<Integer> steps) {
        TreeSet<Integer> set = new TreeSet<>((a, b) -> Integer.compare(b, a));
        set.add(100);
        if (steps != null) {
            for (Integer step : steps) {
                if (step != null) {
                    set.add(clamp(step, MIN_STEP, 100));
                }
            }
        }
        List<Integer> out = new ArrayList<>(set);
        return out.size() > MAX_STEPS ? new ArrayList<>(out.subList(0, MAX_STEPS)) : out;
    }

    /** Parses "100, 85, 70" (also accepts '%', spaces and semicolons). Returns null if nothing valid. */
    public static List<Integer> parseSteps(String text) {
        List<Integer> parsed = new ArrayList<>();
        for (String part : text.split("[,;\\s]+")) {
            String p = part.replace("%", "").trim();
            if (p.isEmpty()) {
                continue;
            }
            try {
                parsed.add(Integer.parseInt(p));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return parsed.isEmpty() ? null : normaliseSteps(parsed);
    }

    public static String formatSteps(List<Integer> steps) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < steps.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(steps.get(i));
        }
        return sb.toString();
    }

    public ScaleController.Settings toSettings() {
        int[] steps = resolutionSteps.stream().mapToInt(Integer::intValue).toArray();
        return new ScaleController.Settings(
                enabled,
                targetFps,
                steps,
                dropDelayMs * 1_000_000L,
                recoveryDelayMs * 1_000_000L,
                gpuBottleneckCheck,
                recoveryHeadroom
        );
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
