package dev.adaptiveres.neoforge;

import dev.adaptiveres.AdaptiveRes;
import dev.adaptiveres.client.AdaptiveResConfigScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** Thin NeoForge entry point: registers the config screen for the mod list and initialises the mod. */
@Mod(value = AdaptiveRes.MOD_ID, dist = Dist.CLIENT)
public final class AdaptiveResNeoForge {
    public AdaptiveResNeoForge(ModContainer container) {
        AdaptiveRes.init(FMLPaths.CONFIGDIR.get());
        container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new AdaptiveResConfigScreen(parent));
    }
}
