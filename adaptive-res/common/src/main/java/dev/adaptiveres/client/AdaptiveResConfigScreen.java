package dev.adaptiveres.client;

import dev.adaptiveres.AdaptiveRes;
import dev.adaptiveres.config.AdaptiveResConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * The mod's settings screen, built from vanilla option widgets so it looks like the video settings.
 * Opened from the pause menu button, Mod Menu (Fabric) or the NeoForge mod list. Every change is
 * applied live; the JSON file is written when the screen closes.
 */
public class AdaptiveResConfigScreen extends OptionsSubScreen {
    private static final int VALID_COLOR = 0xFFE0E0E0;
    private static final int INVALID_COLOR = 0xFFFF6060;

    private @Nullable EditBox stepsBox;

    public AdaptiveResConfigScreen(@Nullable Screen parent) {
        super(parent, Minecraft.getInstance().options, Component.translatable("adaptiveres.config.title"));
    }

    @Override
    protected void addOptions() {
        AdaptiveResConfig c = AdaptiveRes.config();

        list.addBig(bool("enabled", c.enabled, v -> c.enabled = v));
        list.addSmall(
                intSlider("target_fps", AdaptiveResConfig.MIN_FPS, AdaptiveResConfig.MAX_FPS, c.targetFps,
                        v -> Component.translatable("adaptiveres.config.value.fps", v), v -> c.targetFps = v),
                bool("gpu_check", c.gpuBottleneckCheck, v -> c.gpuBottleneckCheck = v)
        );

        list.addHeader(Component.translatable("adaptiveres.config.steps"));
        EditBox box = new EditBox(minecraft.font, 310, 20, Component.translatable("adaptiveres.config.steps"));
        box.setMaxLength(64);
        box.setValue(AdaptiveResConfig.formatSteps(c.resolutionSteps));
        box.setHint(Component.translatable("adaptiveres.config.steps.hint"));
        box.setTooltip(Tooltip.create(Component.translatable("adaptiveres.config.steps.tooltip")));
        box.setResponder(text -> {
            List<Integer> parsed = AdaptiveResConfig.parseSteps(text);
            box.setTextColor(parsed == null ? INVALID_COLOR : VALID_COLOR);
            if (parsed != null) {
                c.resolutionSteps = parsed;
                AdaptiveRes.applyConfig();
            }
        });
        stepsBox = box;
        list.addBig(box);

        list.addSmall(
                // 0 - 2000 ms in 50 ms steps: dropping should be quick.
                intSlider("drop_delay", 0, 40, c.dropDelayMs / 50,
                        v -> Component.translatable("adaptiveres.config.value.ms", v * 50), v -> c.dropDelayMs = v * 50),
                // 0.5 - 15 s in 0.25 s steps: recovery should wait for steady headroom.
                intSlider("recovery_delay", 2, 60, c.recoveryDelayMs / 250,
                        v -> Component.translatable("adaptiveres.config.value.seconds", String.format("%.2f", v / 4.0)),
                        v -> c.recoveryDelayMs = v * 250)
        );
        list.addSmall(
                bool("debug_overlay", c.debugOverlay, v -> c.debugOverlay = v),
                intSlider("headroom", 50, 100, (int) Math.round(c.recoveryHeadroom * 100),
                        v -> Component.translatable("adaptiveres.config.value.percent", v), v -> c.recoveryHeadroom = v / 100.0)
        );
    }

    @Override
    protected void addFooter() {
        LinearLayout footer = layout.addToFooter(LinearLayout.horizontal().spacing(8));
        footer.addChild(Button.builder(Component.translatable("adaptiveres.config.reset"), b -> resetToDefaults()).width(150).build());
        footer.addChild(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(150).build());
    }

    private void resetToDefaults() {
        AdaptiveResConfig defaults = new AdaptiveResConfig();
        AdaptiveResConfig c = AdaptiveRes.config();
        c.enabled = defaults.enabled;
        c.targetFps = defaults.targetFps;
        c.resolutionSteps = defaults.resolutionSteps;
        c.dropDelayMs = defaults.dropDelayMs;
        c.recoveryDelayMs = defaults.recoveryDelayMs;
        c.gpuBottleneckCheck = defaults.gpuBottleneckCheck;
        c.recoveryHeadroom = defaults.recoveryHeadroom;
        c.debugOverlay = defaults.debugOverlay;
        AdaptiveRes.applyConfig();
        rebuildWidgets();
    }

    @Override
    public void removed() {
        if (stepsBox != null) {
            List<Integer> parsed = AdaptiveResConfig.parseSteps(stepsBox.getValue());
            if (parsed != null) {
                AdaptiveRes.config().resolutionSteps = parsed;
            }
        }
        AdaptiveRes.saveConfig();
        super.removed();
    }

    // ---- small helpers around vanilla OptionInstance -----------------------------------------------

    private static OptionInstance<Boolean> bool(String key, boolean value, java.util.function.Consumer<Boolean> setter) {
        return OptionInstance.createBoolean(
                "adaptiveres.config." + key,
                OptionInstance.cachedConstantTooltip(Component.translatable("adaptiveres.config." + key + ".tooltip")),
                value,
                v -> {
                    setter.accept(v);
                    AdaptiveRes.applyConfig();
                });
    }

    private static OptionInstance<Integer> intSlider(String key, int min, int max, int value,
                                                     IntFunction<Component> label, IntConsumer setter) {
        return new OptionInstance<>(
                "adaptiveres.config." + key,
                OptionInstance.cachedConstantTooltip(Component.translatable("adaptiveres.config." + key + ".tooltip")),
                (caption, v) -> Options.genericValueLabel(caption, label.apply(v)),
                new OptionInstance.IntRange(min, max),
                Math.max(min, Math.min(max, value)),
                v -> {
                    setter.accept(v);
                    AdaptiveRes.applyConfig();
                });
    }
}
