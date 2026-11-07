package org.enyo.lumen.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

public final class LumenCommands {
    private LumenCommands() { }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(literal("lumen")
                .executes(context -> run(context.getSource(), () -> LumenShaderManager.INSTANCE.status()))
                .then(literal("status").executes(context -> run(context.getSource(), () -> LumenShaderManager.INSTANCE.status())))
                .then(literal("list").executes(context -> run(context.getSource(), () -> "Lumen packs: " + String.join(", ", LumenShaderManager.INSTANCE.packs().list()))))
                .then(literal("capabilities").executes(context -> run(context.getSource(), () -> "Lumen features: " + org.enyo.lumen.client.pack.PackCapabilities.SUPPORTED)))
                .then(literal("options").executes(context -> run(context.getSource(), () -> LumenShaderManager.INSTANCE.options())))
                .then(literal("option").then(argument("name", StringArgumentType.word()).then(argument("value", StringArgumentType.word())
                        .executes(context -> runDeferred(context.getSource(), () -> {
                            LumenShaderManager.INSTANCE.requestOption(StringArgumentType.getString(context, "name"), StringArgumentType.getString(context, "value"));
                            return LumenShaderManager.INSTANCE.options();
                        })))))
                .then(literal("profile").then(argument("name", StringArgumentType.word()).executes(context -> runDeferred(context.getSource(), () -> {
                    LumenShaderManager.INSTANCE.requestProfile(StringArgumentType.getString(context, "name"));
                    return LumenShaderManager.INSTANCE.options();
                }))))
                .then(literal("select").then(argument("pack", StringArgumentType.greedyString())
                        .suggests((context, builder) -> {
                            try {
                                String prefix = builder.getRemainingLowerCase();
                                for (String pack : LumenShaderManager.INSTANCE.packs().list()) {
                                    if (pack.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) builder.suggest(pack);
                                }
                            } catch (java.io.IOException ignored) { }
                            return builder.buildFuture();
                        })
                        .executes(context -> runDeferred(context.getSource(), () -> {
                            LumenShaderManager.INSTANCE.requestSelection(StringArgumentType.getString(context, "pack"), null);
                            return LumenShaderManager.INSTANCE.status();
                        }))))
                .then(literal("record")
                        .executes(context -> run(context.getSource(), () -> LumenRecorder.start(30)))
                        .then(argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(5, 300))
                                .executes(context -> run(context.getSource(), () -> LumenRecorder.start(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(context, "seconds"))))))
                .then(literal("reload").executes(context -> runDeferred(context.getSource(), () -> {
                    LumenShaderManager.INSTANCE.requestReload(null);
                    return LumenShaderManager.INSTANCE.status();
                })))
                .then(literal("off").executes(context -> run(context.getSource(), () -> {
                    LumenShaderManager.INSTANCE.off();
                    return "Lumen shaders disabled.";
                })))));
    }

    private static int run(FabricClientCommandSource source, Action action) {
        try {
            source.sendFeedback(Component.literal(action.run()));
            return 1;
        } catch (Exception exception) {
            source.sendError(Component.literal("Lumen: " + exception.getMessage()));
            LumenClient.LOGGER.warn("Lumen command failed", exception);
            return 0;
        }
    }
    private static int runDeferred(FabricClientCommandSource source, Action action) {
        // ChatScreen closes itself after command handling. Open the loader after
        // that close so it cannot immediately dismiss the compilation screen.
        org.enyo.lumen.client.gui.ShaderLoadingScreen.afterScreenEvents(() -> {
            if (net.minecraft.client.Minecraft.getInstance().player == source.getPlayer()) run(source, action);
        });
        return 1;
    }

    @FunctionalInterface
    private interface Action { String run() throws Exception; }
}
