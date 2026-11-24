package org.enyo.lumen.client.dev;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.gui.LumenPackScreen;
import org.enyo.lumen.client.gui.LumenOptionsScreen;
import org.enyo.lumen.client.gui.LumenSettingsScreen;
import org.enyo.lumen.client.gui.TerrainScreen;

/** Exercises visible widgets and their actual actions in an isolated client. */
public final class GuiSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        if (!FabricLoader.getInstance().isDevelopmentEnvironment() || !Boolean.getBoolean("lumen.guiSmokeTest")) return;
        context.setScreen(() -> new TerrainScreen(null));
        context.runOnClient(client -> {
            boolean cpuCoresVisible = client.gui.screen().children().stream().anyMatch(
                    widget -> widget instanceof Button button && button.getMessage().getString().startsWith("CPU cores: "));
            if (cpuCoresVisible != LumenShaderManager.INSTANCE.supportsVCacheAffinity()) {
                throw new AssertionError("CPU cores control does not match the supported topology");
            }
            LumenClient.LOGGER.info("LUMEN_CPU_CORES_UI: PASS (control visible={})", cpuCoresVisible);
        });
        if (FabricLoader.getInstance().isModLoaded("sodium")) {
            context.runOnClient(client -> {
                try {
                    Screen screen = (Screen) Class.forName("net.caffeinemc.mods.sodium.client.gui.VideoSettingsScreen")
                            .getMethod("createScreen", Screen.class).invoke(null, new Object[]{null});
                    client.gui.setScreen(screen);
                    Object config = Class.forName("net.caffeinemc.mods.sodium.client.config.ConfigManager").getField("CONFIG").get(null);
                    var mods = (java.util.List<?>) config.getClass().getMethod("getModOptions").invoke(config);
                    Object lumen = mods.stream().filter(mod -> {
                        try { return mod.getClass().getMethod("configId").invoke(mod).equals("lumen"); }
                        catch (Exception e) { throw new AssertionError(e); }
                    }).findFirst().orElseThrow(() -> new AssertionError("Missing Lumen Sodium section"));
                    var pages = (java.util.List<?>) lumen.getClass().getMethod("pages").invoke(lumen);
                    if (pages.size() != 2) throw new AssertionError("Expected Shader Packs and Settings pages");
                } catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitTicks(4);
            context.takeScreenshot("lumen-sodium-sidebar");
            context.runOnClient(client -> {
                try {
                    Object config = Class.forName("net.caffeinemc.mods.sodium.client.config.ConfigManager").getField("CONFIG").get(null);
                    for (Object mod : (java.util.List<?>) config.getClass().getMethod("getModOptions").invoke(config)) {
                        if (!mod.getClass().getMethod("configId").invoke(mod).equals("lumen")) continue;
                        Screen parent = client.gui.screen();
                        var destinations = new java.util.HashSet<Class<?>>();
                        for (Object page : (java.util.List<?>) mod.getClass().getMethod("pages").invoke(mod)) {
                            @SuppressWarnings("unchecked") var open = (java.util.function.Consumer<Screen>) page.getClass().getMethod("currentScreenConsumer").invoke(page);
                            open.accept(parent);
                            destinations.add(client.gui.screen().getClass());
                            client.gui.screen().onClose();
                            if (client.gui.screen() != parent) throw new AssertionError("Sidebar return failed");
                        }
                        if (!destinations.equals(java.util.Set.of(LumenPackScreen.class, LumenSettingsScreen.class))) {
                            throw new AssertionError("Sodium sidebar opened the wrong Lumen settings pages");
                        }
                    }
                } catch (Exception e) { throw new AssertionError(e); }
            });
        } else {
            context.setScreen(() -> new net.minecraft.client.gui.screens.options.VideoSettingsScreen(null, Minecraft.getInstance(), Minecraft.getInstance().options));
            context.takeScreenshot("lumen-vanilla-video-settings");
            click(context, "Lumen Shader Packs");
            context.waitForScreen(LumenPackScreen.class);
        }
        context.setScreen(() -> new LumenPackScreen(null));
        click(context, "Lumen-Terrain");
        click(context, "Apply");
        context.runOnClient(client -> {
            if (!LumenShaderManager.INSTANCE.selectedPack().equals("Lumen-Terrain")) throw new AssertionError("Selection failed");
        });
        context.takeScreenshot("lumen-pack-selection");
        click(context, "Pack Settings");
        click(context, "Profile: NORMALS");
        click(context, "Apply");
        while (context.computeOnClient(client -> client.gui.screen().children().stream().anyMatch(widget -> widget instanceof Button b && b.getMessage().getString().equals("Next") && b.active))) click(context, "Next");
        context.runOnClient(client -> {
            try {
                if (!LumenShaderManager.INSTANCE.selectedPackInfo().optionValues().get("VIEW").equals("1")) throw new AssertionError("Profile not saved");
                // Invalid input must leave persistent settings untouched.
                for (var widget : client.gui.screen().children()) if (widget instanceof EditBox box) box.setValue("invalid");
            } catch (Exception e) { throw new AssertionError(e); }
        });
        click(context, "Apply");
        context.runOnClient(client -> {
            try {
                if (!LumenShaderManager.INSTANCE.selectedPackInfo().optionValues().get("VIEW").equals("1")) throw new AssertionError("Invalid option saved");
            } catch (Exception e) { throw new AssertionError(e); }
        });
        context.takeScreenshot("lumen-options-validation");
        click(context, "Defaults"); click(context, "Apply");
        context.takeScreenshot("lumen-pack-options");
        click(context, "Done"); click(context, "Shaders: ON"); click(context, "Apply");
        context.runOnClient(client -> {
            if (!LumenShaderManager.INSTANCE.selectedPack().isEmpty()) throw new AssertionError("Off not saved");
        });
        click(context, "Done");
        if (context.computeOnClient(client -> {
            try { return LumenShaderManager.INSTANCE.packs().list().contains("Solas Shader V3.7b"); }
            catch (Exception e) { throw new AssertionError(e); }
        })) {
            context.setScreen(() -> new LumenPackScreen(null));
            click(context, "Solas Shader V3.7b"); click(context, "Pack Settings");
            context.takeScreenshot("lumen-solas-original-settings");
            click(context, "Water...");
            context.takeScreenshot("lumen-solas-water-settings");
            click(context, "Back"); click(context, "Close");
            click(context, "Back");
            context.runOnClient(client -> { if (!LumenShaderManager.INSTANCE.selectedPack().equals("Solas Shader V3.7b")) throw new AssertionError("Menu exit did not apply the selected original pack"); });
            context.setScreen(() -> new LumenPackScreen(null));
            context.takeScreenshot("lumen-solas-compatibility-status");
            click(context, "Shaders: ON");click(context, "Back");
            context.runOnClient(client -> { if (!LumenShaderManager.INSTANCE.selectedPack().isEmpty()) throw new AssertionError("Menu exit did not apply Off"); });
        }
        LumenClient.LOGGER.info("LUMEN_GUI_SMOKE: PASS (sidebar registration, selection, profiles, validation, defaults, original Solas menus, off and navigation)");
    }
    private static void click(ClientGameTestContext context, String label) {
        int attempts = 0;
        while (!context.computeOnClient(client -> client.gui.screen().children().stream().anyMatch(widget -> widget instanceof Button b && b.getMessage().getString().equals(label)))) {
            if (++attempts > 100) throw new AssertionError("Could not scroll to button: " + label);
            boolean hasNext = context.computeOnClient(client -> client.gui.screen().children().stream().anyMatch(widget -> widget instanceof Button b && b.getMessage().getString().equals("Next") && b.active));
            if (!hasNext) {
                boolean scrolled = context.computeOnClient(client -> (client.gui.screen() instanceof LumenPackScreen || client.gui.screen() instanceof LumenOptionsScreen) && client.gui.screen().mouseScrolled(160, 90, 0, -1));
                if (!scrolled) throw new AssertionError("Missing button: " + label);
                continue;
            }
            click(context, "Next");
        }
        context.runOnClient(client -> {
            var button = client.gui.screen().children().stream().filter(widget -> widget instanceof Button b && b.getMessage().getString().equals(label))
                    .map(widget -> (Button)widget).findFirst().orElseThrow(() -> new AssertionError("Missing button: " + label));
            button.onPress(new net.minecraft.client.input.KeyEvent(40, 13, 0) /* 26.3 SDL Return */);
        });
        context.waitTicks(2);
    }
}

