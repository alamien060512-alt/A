package dev.adaptiveres.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.adaptiveres.client.AdaptiveResConfigScreen;

/** Mod Menu "configure" button. Only loaded when Mod Menu is installed. */
public final class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return AdaptiveResConfigScreen::new;
    }
}
