package org.enyo.lumen.client.dev;

import com.mojang.serialization.JsonOps;
import com.google.gson.JsonPrimitive;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.OptionInstance;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.render.FramerateCeiling;

/** Max Framerate reaches 500 before Unlimited in vanilla and Sodium, and 320 survives options.txt (the limiter patch is require=1, so launching proves it). */
public final class FramerateCeilingSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> {
            var option = client.options.framerateLimit();
            var slider = (OptionInstance.SliderableValueSet<Integer>) option.values();
            check(slider.fromSliderValue(1.0) == FramerateCeiling.UNLIMITED, "slider top is " + slider.fromSliderValue(1.0));
            check(slider.validateValue(320).orElse(-1) == 320, "320 rejected by slider");
            check(option.codec().parse(JsonOps.INSTANCE, new JsonPrimitive(320)).result().orElse(-1) == 320, "320 not loadable from options.txt");
            option.set(500);
            check(option.createButton(client.options).getMessage().getString().contains("500"), "500 label: " + option.createButton(client.options).getMessage().getString());
            option.set(FramerateCeiling.UNLIMITED);
            String unlimited = option.createButton(client.options).getMessage().getString();
            check(!unlimited.contains(String.valueOf(FramerateCeiling.UNLIMITED)), "top label: " + unlimited);
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium")) {
                try {
                    Class.forName("net.caffeinemc.mods.sodium.client.gui.SodiumConfigBuilder");
                    var formatter = (net.caffeinemc.mods.sodium.api.config.option.ControlValueFormatter)
                            Class.forName("net.caffeinemc.mods.sodium.client.gui.options.control.ControlValueFormatterImpls").getMethod("fpsLimit").invoke(null);
                    check(formatter.format(500).getString().contains("500"), "Sodium 500 label: " + formatter.format(500).getString());
                    check(formatter.format(260).getString().contains("260"), "Sodium 260 label: " + formatter.format(260).getString());
                    check(formatter.format(FramerateCeiling.UNLIMITED).getString().equals(unlimited.substring(unlimited.indexOf(':') + 1).trim()), "Sodium top label: " + formatter.format(FramerateCeiling.UNLIMITED).getString());
                } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            }
            option.set(120);
        });
        LumenClient.LOGGER.info("LUMEN_FRAMERATE_CEILING: PASS (500 max, Unlimited at top, saved 320 loads, Sodium labels)");
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
