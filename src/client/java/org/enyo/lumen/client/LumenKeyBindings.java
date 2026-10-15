package org.enyo.lumen.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/** Normal Minecraft key mapping: K by default, persisted and rebindable in Controls. */
final class LumenKeyBindings {
    private LumenKeyBindings() { }
    static void register() {
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("lumen", "shaders"));
        var toggle = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lumen.toggle_shaders",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, category));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggle.consumeClick()) {
                if (client.gui.screen() != null || client.gui.overlay() != null || client.player == null || LumenShaderManager.INSTANCE == null) continue;
                try {
                    LumenShaderManager.INSTANCE.requestToggle();
                    client.gui.hud.setOverlayMessage(Component.literal(LumenShaderManager.INSTANCE.selectedPack().isBlank()
                            ? "Lumen shaders: Off" : "Lumen shaders: " + LumenShaderManager.INSTANCE.selectedPack()), true);
                } catch (java.io.IOException | RuntimeException exception) {
                    LumenClient.LOGGER.error("Could not toggle Lumen shaders", exception);
                    client.gui.hud.setOverlayMessage(Component.literal("Lumen: " + exception.getMessage()), true);
                }
            }
        });
    }
}
