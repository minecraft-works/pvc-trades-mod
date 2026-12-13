package com.minecraftworks.pvctrades.client.screen;

import java.util.Objects;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

import com.minecraftworks.pvctrades.PvcTradesClient;

/** Mod Menu's settings button for this mod (the {@code modmenu} entrypoint; Mod Menu is optional). */
public final class ModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            PvcTradesClient.Running mod =
                    Objects.requireNonNull(PvcTradesClient.running(), "PVC Trades not initialised");
            return new SettingsScreen(parent, mod.config(), mod.controller());
        };
    }
}
