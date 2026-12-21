package dev.adaptiveres.mc;

import net.minecraft.resources.Identifier;

/** Vanilla full-screen vertex shaders for Minecraft 26.4. */
public final class VanillaShaders {
    public static final Identifier FULLSCREEN_VERTEX = Identifier.withDefaultNamespace("core/screentriangle");
    public static final Identifier ROTSCALE_VERTEX = Identifier.withDefaultNamespace("post/rotscale");

    private VanillaShaders() {
    }
}
