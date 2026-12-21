package dev.adaptiveres.client;

import dev.adaptiveres.AdaptiveRes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 20×20 icon button (with tooltip) that opens {@link AdaptiveResConfigScreen}. */
public final class PauseMenuButton {
    public static final Identifier SPRITE = Identifier.fromNamespaceAndPath(AdaptiveRes.MOD_ID, "icon/adaptive_res");

    private PauseMenuButton() {
    }

    public static Button create(Screen parent) {
        return SpriteIconButton.builder(
                        Component.translatable("adaptiveres.pause.button"),
                        button -> Minecraft.getInstance().gui.setScreen(new AdaptiveResConfigScreen(parent)),
                        true)
                .width(20)
                .sprite(SPRITE, 16, 16)
                .withTootip()
                .build();
    }
}
