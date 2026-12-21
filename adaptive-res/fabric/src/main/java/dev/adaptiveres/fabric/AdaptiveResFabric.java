package dev.adaptiveres.fabric;

import dev.adaptiveres.AdaptiveRes;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

/** Thin Fabric entry point: everything else lives in the common module. */
public final class AdaptiveResFabric implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        AdaptiveRes.init(FabricLoader.getInstance().getConfigDir());
    }
}
