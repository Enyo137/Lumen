package org.enyo.lumen.client.dev;

import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.gui.ShaderLoadingScreen;

public final class ShaderLoadingSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        var joined = new AtomicInteger();
        context.runOnClient(client -> {
            try {
                LumenShaderManager.INSTANCE.off();
                LumenShaderManager.INSTANCE.stageSelection("Lumen-Terrain");
                if (LumenShaderManager.INSTANCE.activeRenderer() != null) throw new AssertionError("Menu selection compiled shaders");
                var info = LumenShaderManager.INSTANCE.selectedPackInfo();
                LumenShaderManager.INSTANCE.applyPackOptions(info.fileName(), info.optionValues());
                if (LumenShaderManager.INSTANCE.activeRenderer() != null) throw new AssertionError("Closing unchanged options compiled menu shaders");
                if (!ShaderLoadingScreen.beforeJoin(client, () -> { joined.incrementAndGet(); client.gui.setScreen(new TitleScreen()); })) throw new AssertionError("Join was not gated");
            } catch (Exception e) { throw new AssertionError(e); }
        });
        context.takeScreenshot("lumen-shader-loading");
        context.waitFor(client -> joined.get() == 1, 1200);
        context.runOnClient(client -> {
            if (LumenShaderManager.INSTANCE.activeRenderer() == null) throw new AssertionError("Joined before renderer was ready");
            if (org.enyo.lumen.client.ShaderLoadingActivity.active()) throw new AssertionError("Loading network scope leaked after joining");
        });
        context.runOnClient(client -> {
            try {
                LumenShaderManager.INSTANCE.off();
                LumenShaderManager.INSTANCE.stageSelection("Lumen-Engine");
                if (!ShaderLoadingScreen.beforeJoin(client, () -> { joined.incrementAndGet(); client.gui.setScreen(new TitleScreen()); })) throw new AssertionError("Cancel join was not gated");
                var screen = client.gui.screen(); screen.tick(); screen.tick(); screen.tick();
                if (joined.get() != 1) throw new AssertionError("Join started before cancellation");
                screen.onClose();
                if (!LumenShaderManager.INSTANCE.selectedPack().isBlank()) throw new AssertionError("Cancel did not turn shaders off");
            } catch (Exception e) { throw new AssertionError(e); }
        });
        context.waitFor(client -> joined.get() == 2, 40);
        context.waitTicks(10);
        var partial = new java.util.concurrent.atomic.AtomicReference<LumenShaderManager.ShaderLoading>();
        context.runOnClient(client -> {
            try {
                LumenShaderManager.INSTANCE.stageSelection("Lumen-Engine");
                partial.set(LumenShaderManager.INSTANCE.beginJoinPreparation());
            } catch (Exception e) { throw new AssertionError(e); }
        });
        context.waitFor(client -> {
            if (partial.get().advance()) throw new AssertionError("Preparation installed during its first batch");
            return !partial.get().message().startsWith("Reading");
        }, 400);
        context.runOnClient(client -> {
            if (partial.get().advance()) throw new AssertionError("Preparation installed before cancellation");
            partial.get().close(); // Retire a partially compiled GPU renderer too.
            try { LumenShaderManager.INSTANCE.off(); } catch (Exception e) { throw new AssertionError(e); }
        });
        context.runOnClient(client -> {
            if (LumenShaderManager.INSTANCE.activeRenderer() != null || joined.get() != 2) throw new AssertionError("Cancelled loader published a renderer later");
            try {
                LumenShaderManager.INSTANCE.stageSelection("Lumen-Terrain");
                ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString("127.0.0.1:1"),
                    new ServerData("Lumen test", "127.0.0.1:1", ServerData.Type.OTHER), false, null);
                if (!(client.gui.screen() instanceof ShaderLoadingScreen)) throw new AssertionError("Multiplayer connected before shader loading");
                // Dismiss the gate without resuming this deliberately invalid local connection.
                client.gui.setScreen(new TitleScreen());
                LumenShaderManager.INSTANCE.off();
                LumenShaderManager.INSTANCE.stageSelection("Lumen-Terrain");
            } catch (Exception e) { throw new AssertionError(e); }
        });
        try (var world = context.worldBuilder().create()) {
            context.runOnClient(client -> {
                if (LumenShaderManager.INSTANCE.activeRenderer() == null) throw new AssertionError("Singleplayer started before shader preparation");
                try {
                    if (!LumenShaderManager.INSTANCE.requestSelection("Lumen-Engine", null)) throw new AssertionError("In-world selection was not gated");
                    var screen = (ShaderLoadingScreen)client.gui.screen();
                    screen.tick(); screen.tick(); screen.tick();
                    if (screen.progress() != 0 || LumenShaderManager.INSTANCE.activeRenderer() != null) throw new AssertionError("Compiled before presenting the loading screen");
                    ShaderLoadingConnectionSmoke.verify(client);
                } catch (Exception e) { throw new AssertionError(e); }
            });
            context.takeScreenshot("lumen-in-world-compiling");
            context.waitFor(client -> client.gui.screen() instanceof ShaderLoadingScreen screen && screen.progress() > .08f, 600);
            context.runOnClient(client -> {
                var screen = (ShaderLoadingScreen)client.gui.screen();
                if (screen.renderedFrames() < 2) throw new AssertionError("Compilation began before two visible frames");
            });
            context.takeScreenshot("lumen-compilation-progress");
            context.waitFor(client -> !(client.gui.screen() instanceof ShaderLoadingScreen), 1200);
            context.runOnClient(client -> {
                if (LumenShaderManager.INSTANCE.activeRenderer() == null || client.getConnection() == null) throw new AssertionError("In-world loading failed or disconnected");
                if (org.enyo.lumen.client.ShaderLoadingActivity.active()) throw new AssertionError("Loading scope leaked");
                try {
                    var info = LumenShaderManager.INSTANCE.selectedPackInfo();
                    if (LumenShaderManager.INSTANCE.stagePackOptions(info, info.optionValues(), null)) throw new AssertionError("Unchanged options recompiled");
                    LumenShaderManager.INSTANCE.requestReload(null);
                    client.gui.screen().onClose();
                } catch (Exception e) { throw new AssertionError(e); }
            });
            context.waitFor(client -> !(client.gui.screen() instanceof ShaderLoadingScreen), 40);
            context.runOnClient(client -> {
                if (!LumenShaderManager.INSTANCE.selectedPack().isBlank() || LumenShaderManager.INSTANCE.activeRenderer() != null || client.getConnection() == null)
                    throw new AssertionError("Cancel did not disable shaders and retain the connection");
                var chat = new net.minecraft.client.gui.screens.ChatScreen("/lumen select Lumen-Terrain", false);
                client.gui.setScreen(chat);
                chat.keyPressed(new net.minecraft.client.input.KeyEvent(40, 13, 0) /* 26.3 SDL Return */);
            });
            context.waitFor(client -> client.gui.screen() instanceof ShaderLoadingScreen, 40);
            context.runOnClient(client -> client.gui.screen().onClose());
            context.waitFor(client -> !(client.gui.screen() instanceof ShaderLoadingScreen), 40);
            context.runOnClient(client -> {
                if (org.enyo.lumen.client.ShaderLoadingActivity.active()) throw new AssertionError("Command cancellation leaked loading state");
                try { LumenShaderManager.INSTANCE.off(); } catch (Exception e) { throw new AssertionError(e); }
            });
        }
        LumenClient.LOGGER.info("LUMEN_SHADER_LOADING: PASS (visible progress before compilation, deferred menu selection, preparation before join, in-world loading/cancel, off-thread keep-alive/ping, multiplayer gate and singleplayer load)");
    }
}
