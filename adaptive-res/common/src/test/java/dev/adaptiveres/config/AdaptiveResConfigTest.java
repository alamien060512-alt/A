package dev.adaptiveres.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdaptiveResConfigTest {
    @Test
    void parsesAndNormalisesSteps() {
        assertEquals(List.of(100, 85, 70), AdaptiveResConfig.parseSteps("70, 85"));
        assertEquals(List.of(100, 90, 25), AdaptiveResConfig.parseSteps("90% ; 10 100"));
        assertNull(AdaptiveResConfig.parseSteps("abc"));
        assertNull(AdaptiveResConfig.parseSteps("  "));
    }

    @Test
    void roundTripsThroughJson(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("adaptiveres.json");
        AdaptiveResConfig config = AdaptiveResConfig.load(file, msg -> fail(msg));
        assertTrue(Files.exists(file), "defaults are written on first load");
        config.targetFps = 144;
        config.resolutionSteps = List.of(100, 80, 60, 50);
        config.debugOverlay = true;
        config.save(msg -> fail(msg));

        AdaptiveResConfig loaded = AdaptiveResConfig.load(file, msg -> fail(msg));
        assertEquals(144, loaded.targetFps);
        assertEquals(List.of(100, 80, 60, 50), loaded.resolutionSteps);
        assertTrue(loaded.debugOverlay);
    }

    @Test
    void clampsBadValues(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("adaptiveres.json");
        Files.writeString(file, "{\"targetFps\": 5, \"resolutionSteps\": [300, 5], \"recoveryDelayMs\": -1}");
        AdaptiveResConfig loaded = AdaptiveResConfig.load(file, msg -> fail(msg));
        assertEquals(AdaptiveResConfig.MIN_FPS, loaded.targetFps);
        assertEquals(List.of(100, 25), loaded.resolutionSteps);
        assertEquals(250, loaded.recoveryDelayMs);
    }

    @Test
    void survivesCorruptFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("adaptiveres.json");
        Files.writeString(file, "{ not json");
        StringBuilder warnings = new StringBuilder();
        AdaptiveResConfig loaded = AdaptiveResConfig.load(file, warnings::append);
        assertEquals(60, loaded.targetFps);
        assertFalse(warnings.isEmpty());
    }
}
