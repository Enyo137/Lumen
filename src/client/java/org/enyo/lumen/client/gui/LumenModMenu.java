package org.enyo.lumen.client.gui;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Loaded by Mod Menu's optional entrypoint only: Lumen's "Config" button opens the settings hub. */
public final class LumenModMenu implements ModMenuApi {
    @Override public ConfigScreenFactory<?> getModConfigScreenFactory() { return LumenGui::settings; }
}
