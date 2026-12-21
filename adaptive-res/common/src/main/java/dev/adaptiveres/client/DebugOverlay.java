package dev.adaptiveres.client;

import dev.adaptiveres.AdaptiveRes;
import dev.adaptiveres.core.Limiter;
import dev.adaptiveres.core.ScaleController;
import dev.adaptiveres.render.DynamicResolution;
import dev.adaptiveres.vulkan.VulkanBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Locale;

/**
 * Compact one-line overlay in the top-left corner, e.g.
 * {@code 85% 1632×918 · GPU 14.2 ms · CPU 6.1 ms · GPU-bound}. Hidden while the F3 screen is open.
 */
public final class DebugOverlay {
    private static final int BACKGROUND = 0x90000000;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int GPU_COLOR = 0xFFFF8060;
    private static final int CPU_COLOR = 0xFF60C0FF;
    private static final int OK_COLOR = 0xFF80FF80;

    private DebugOverlay() {
    }

    public static void extract(GuiGraphicsExtractor graphics) {
        if (!AdaptiveRes.config().debugOverlay) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.debugEntries.isOverlayVisible()) {
            return;
        }
        Font font = mc.font;
        ScaleController controller = AdaptiveRes.controller();
        String text;
        int color;
        if (!VulkanBridge.isVulkan()) {
            text = "AdaptiveRes: inactive (not running on Vulkan)";
            color = TEXT;
        } else {
            double scale = DynamicResolution.appliedScale();
            String size = scale < 0.999
                    ? DynamicResolution.scaledWidth() + "x" + DynamicResolution.scaledHeight()
                    : mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight();
            Limiter limiter = controller.limiter();
            String limiterText = switch (limiter) {
                case GPU -> "GPU-bound";
                case CPU -> "CPU-bound";
                case BALANCED -> "balanced";
                case UNKNOWN -> AdaptiveRes.gpuTimingAvailable() ? "measuring" : "no GPU timer";
            };
            text = String.format(Locale.ROOT, "%d%% %s | GPU %s | CPU %s | %s%s",
                    Math.round(scale * 100), size, ms(controller.gpuMs()), ms(controller.cpuMs()), limiterText,
                    AdaptiveRes.config().enabled ? "" : " | scaling off");
            color = switch (limiter) {
                case GPU -> GPU_COLOR;
                case CPU -> CPU_COLOR;
                case BALANCED -> OK_COLOR;
                case UNKNOWN -> TEXT;
            };
        }
        int width = font.width(text);
        graphics.fill(2, 2, 2 + width + 6, 2 + font.lineHeight + 4, BACKGROUND);
        graphics.text(font, text, 5, 4, color, false);
    }

    private static String ms(double value) {
        return Double.isNaN(value) ? "--" : String.format(Locale.ROOT, "%.1f ms", value);
    }
}
