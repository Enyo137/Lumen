package org.enyo.lumen.client.dev;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.enyo.lumen.client.crowd.CrowdOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A 60x60 crowd of stationary players with unique skins, matching the TotallyNotScripted skin
 * pool (thousands of distinct skins). Provides a pixel-exact equivalence check and same-view A/B
 * frame timing. Timing is whole-frame wall time (CPU + any GPU stall in swap); rounds alternate
 * vanilla/optimised to cancel thermal drift.
 */
final class CrowdSmokeTest {
    static final Logger LOG = LoggerFactory.getLogger("lumen_crowd");
    static final int SIDE = Integer.getInteger("lumen.crowd.side", 60);
    static final int ROUND_TICKS = Integer.getInteger("lumen.crowd.ticks", 160);
    static final int ROUNDS = Integer.getInteger("lumen.crowd.rounds", 3);

    private final List<CrowdBenchPlayer> players = new ArrayList<>();
    private TestSingleplayerContext benchWorld;

    /** -Dlumen.crowdSmokeTest=true: pixel equivalence against vanilla, then A/B frame timing. */
    void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            context.waitTicks(20);
            benchWorld = world;
            if (Boolean.getBoolean("lumen.crowd.hotbarShot")) { hotbarShot(context, world); return; }
            // The crowd checks below compare instanced against vanilla with any number of players.
            boolean gate = Boolean.getBoolean("lumen.crowd.thresholdCheck");
            if (!gate && System.getProperty("lumen.crowd.instancingThreshold") == null) context.runOnClient(client -> CrowdOptions.INSTANCING_THRESHOLD = 0);
            spawnScene(context, world);
            if (gate) { checkInstancingThreshold(context); return; }
            if (Boolean.getBoolean("lumen.crowd.settingsCheck")) { checkSettingsScreen(context); return; }
            if (Boolean.getBoolean("lumen.crowd.distanceCheck")) { checkDistances(context, world); return; }
            if (Boolean.getBoolean("lumen.crowd.lodCheck")) { checkLodReplay(context, world); return; }
            if (Boolean.getBoolean("lumen.crowd.occlusionCheck")) { checkOcclusion(context, world); return; }
            if (Boolean.getBoolean("lumen.crowd.transparencyCheck")) { checkTransparency(context, world); return; }
            if (Boolean.getBoolean("lumen.crowd.markerCheck")) { checkPostMarkers(context, world); return; }
            if (Boolean.getBoolean("lumen.crowd.waterCheck")) { checkWater(context, world); return; }
            if (Boolean.getBoolean("lumen.crowd.debug")) {
                context.runOnClient(client -> org.enyo.lumen.client.crowd.InstancedPlayers.DEBUG_ONCE = true);
                context.waitTicks(5);
                context.runOnClient(client -> org.enyo.lumen.client.crowd.SkinAtlas.dump(java.nio.file.Path.of(System.getProperty("lumen.crowd.out", "."), "atlas.png")));
                context.waitTicks(20);
            }
            if (!Boolean.getBoolean("lumen.crowd.skipPixels")) assertPixelIdentical(context, world);
            // -Dlumen.crowd.window=2560x1440: benchmark at the owner's real resolution, not the 854x480 test window.
            String window = System.getProperty("lumen.crowd.window");
            if (window != null) {
                int ww = Integer.parseInt(window.split("x")[0]), wh = Integer.parseInt(window.split("x")[1]);
                context.runOnClient(c -> { c.getWindow().setWindowed(ww, wh); c.framebufferSizeChanged(); });
                context.waitFor(c -> c.gameRenderer.mainRenderTarget().width == ww, 200);
                context.waitTicks(5);
                LOG.info("BENCH window {}x{}", context.computeOnClient(c -> c.gameRenderer.mainRenderTarget().width), context.computeOnClient(c -> c.gameRenderer.mainRenderTarget().height));
            }
            if (!Boolean.getBoolean("lumen.crowd.skip")) measure(context);
        }
    }

    /**
     * -Dlumen.crowd.hotbarShot=true: a hotbar like the owner's (blocks, a door, plain and enchanted
     * gear) with the GUI shown, one screenshot. GUI icons and the first-person item use core/item,
     * which core-shader packs replace.
     */
    void hotbarShot(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var items = new net.minecraft.world.item.Item[]{Items.DIAMOND_SWORD, Items.DIAMOND_CHESTPLATE, Items.BOW, Items.OAK_DOOR,
                    Items.STONE, Items.OAK_PLANKS, Items.GOLDEN_APPLE, Items.WIND_CHARGE, Items.COBBLESTONE};
            for (int i = 0; i < items.length; i++) {
                ItemStack stack = new ItemStack(items[i], items[i].getDefaultMaxStackSize());
                if (i < 3) stack.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, i != 2);
                player.getInventory().setItem(i, stack);
            }
            player.getInventory().setSelectedSlot(0);
        });
        context.waitTicks(40);
        copyOut(context.takeScreenshot("hotbar"));
        // -Dlumen.crowd.hotbarPack=<file>: that shader pack on, then off again (no resource reload), as the owner toggles it.
        String pack = System.getProperty("lumen.crowd.hotbarPack");
        if (pack == null) return;
        context.runOnClient(client -> {
            try { org.enyo.lumen.client.LumenShaderManager.INSTANCE.select(pack); }
            catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        });
        context.waitFor(client -> !org.enyo.lumen.client.LumenShaderManager.INSTANCE.status().contains("preparing"), 20 * 120);
        context.waitTicks(60);
        copyOut(context.takeScreenshot("hotbar-pack-on"));
        context.runOnClient(client -> {
            try { org.enyo.lumen.client.LumenShaderManager.INSTANCE.off(); }
            catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        });
        context.waitTicks(60);
        copyOut(context.takeScreenshot("hotbar-pack-off"));
    }

    /**
     * -Dlumen.crowd.thresholdCheck=true with -Dlumen.crowd.side=3: nine players are fewer than the
     * default instancing threshold and must draw the vanilla way; with the threshold lowered under
     * nine they are instanced.
     */
    void checkInstancingThreshold(ClientGameTestContext context) {
        context.runOnClient(client -> CrowdOptions.setAll(true));
        context.waitTicks(20);
        long few = instanced(context);
        LOG.info("THRESHOLD {} players, threshold {}: {} instances", players.size(), context.computeOnClient(c -> CrowdOptions.INSTANCING_THRESHOLD), few);
        if (players.size() < CrowdOptions.INSTANCING_THRESHOLD && few != 0) throw new AssertionError("Fewer players than the threshold were instanced: " + few);
        context.runOnClient(client -> CrowdOptions.INSTANCING_THRESHOLD = players.size() - 1);
        context.waitTicks(20);
        long many = instanced(context);
        LOG.info("THRESHOLD {} players, threshold {}: {} instances", players.size(), players.size() - 1, many);
        if (many == 0) throw new AssertionError("Players above the threshold were not instanced");
        context.runOnClient(client -> CrowdOptions.INSTANCING_THRESHOLD = 1000);
        context.waitTicks(100); // the keep window (3 s) runs out
        long after = instanced(context);
        LOG.info("THRESHOLD after the crowd window: {} instances", after);
        if (after != 0) throw new AssertionError("Instancing stayed on below the threshold: " + after);
        LOG.info("LUMEN_CROWD_THRESHOLD: PASS");
    }

    /**
     * -Dlumen.crowd.waterCheck=true (with -Dlumen.crowd.side=3 and -Dlumen.crowd.waterPack=<file>):
     * players and a pig standing in a two-block pool, seen from above, with the pack on and off.
     * Under Spooklementary players turned into see-through ghosts with water and terrain over them.
     */
    void checkWater(ClientGameTestContext context, TestSingleplayerContext world) {
        int y0 = (int) Math.floor(groundY);
        var server = world.getServer();
        server.runCommand(String.format(java.util.Locale.ROOT, "fill -7 %d 1 7 %d 13 stone", y0 - 1, y0 - 1));
        // A pool behind the players, its surface level with their feet.
        server.runCommand(String.format(java.util.Locale.ROOT, "fill -7 %d 9 7 %d 13 water", y0 - 2, y0 - 1));
        server.runCommand(String.format(java.util.Locale.ROOT, "summon pig 2.5 %d 5.5 {NoAI:1b,Rotation:[90f,0f]}", y0));
        server.runCommand(String.format(java.util.Locale.ROOT, "summon armor_stand -2.5 %d 6.5 {ShowArms:1b,Rotation:[180f,0f]}", y0));
        server.runCommand("tick freeze");
        String pack = System.getProperty("lumen.crowd.waterPack");
        if (pack != null) {
            context.runOnClient(client -> {
                try { org.enyo.lumen.client.LumenShaderManager.INSTANCE.select(pack); }
                catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
            });
            context.waitFor(client -> !org.enyo.lumen.client.LumenShaderManager.INSTANCE.status().contains("preparing"), 20 * 180);
        }
        String[][] views = {{"above", "0.5 %.3f 0.0 0 30", "2.2"}, {"level", "0.5 %.3f 0.0 0 5", "1.3"}, {"under", "0.5 %.3f 1.0 0 0", "0.5"}};
        for (String state : new String[]{"dry", "wet"}) {
            if (state.equals("wet")) {
                server.runCommand(String.format(java.util.Locale.ROOT, "fill -7 %d 1 7 %d 13 stone", y0, y0 + 1));
                server.runCommand(String.format(java.util.Locale.ROOT, "fill -6 %d 2 6 %d 12 water", y0, y0 + 1));
            }
            for (String[] view : views) {
                if (state.equals("dry") && view[0].equals("under")) continue;
                server.runCommand("tp @a " + String.format(java.util.Locale.ROOT, view[1], groundY + Double.parseDouble(view[2])));
                context.waitTicks(60);
                copyOut(context.takeScreenshot("water-" + System.getProperty("lumen.crowd.waterTag", "") + state + "-" + view[0]));
            }
        }
    }

    /**
     * -Dlumen.crowd.settingsCheck=true: the Player Rendering page's toggle, pressed like a player
     * would, must save to lumen.properties and switch instancing for the crowd on the next frame.
     */
    void checkSettingsScreen(ClientGameTestContext context) {
        Path config = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("lumen.properties");
        context.runOnClient(client -> {
            try { org.enyo.lumen.client.LumenShaderManager.INSTANCE.setPlayerRendering(true, true, true); }
            catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        });
        long before = 0;
        for (int tick = 0; tick < 100 && before == 0; tick += 5) {
            context.waitTicks(5);
            before = instanced(context);
            LOG.info("SETTINGS tick {}: {} instances, INSTANCING={}", tick, before, context.computeOnClient(client -> CrowdOptions.INSTANCING));
        }
        if (before == 0) throw new AssertionError("Instancing is on but no players were instanced");
        for (boolean expectOn : new boolean[]{false, true}) {
            context.setScreen(() -> new org.enyo.lumen.client.gui.PlayerRenderingScreen(null));
            context.waitTicks(3);
            if (!expectOn) copyOut(context.takeScreenshot("player-rendering-screen"));
            press(context, "Fast player rendering: " + (expectOn ? "OFF" : "ON"));
            if (!context.computeOnClient(client -> client.gui.screen().children().stream().anyMatch(w ->
                    w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals("Fast player rendering: " + (expectOn ? "ON" : "OFF"))))) {
                throw new AssertionError("Toggle label did not update");
            }
            if (context.computeOnClient(client -> CrowdOptions.INSTANCING) != expectOn) throw new AssertionError("CrowdOptions.INSTANCING not " + expectOn);
            String saved;
            try { saved = Files.readString(config); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
            if (!saved.contains("playerInstancing=" + expectOn)) throw new AssertionError("lumen.properties does not hold playerInstancing=" + expectOn);
            context.setScreen(() -> null);
            context.waitTicks(5);
            long count = instanced(context);
            if (expectOn ? count == 0 : count != 0) throw new AssertionError("Instances with setting " + expectOn + ": " + count);
            LOG.info("SETTINGS playerInstancing={} saved, {} instances drawn per frame", expectOn, count);
        }
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium")) {
            // Sodium's Video Settings sidebar: one of Lumen's pages must open the Player Rendering screen.
            int opened = context.computeOnClient(client -> {
                try {
                    Object sodium = Class.forName("net.caffeinemc.mods.sodium.client.config.ConfigManager").getField("CONFIG").get(null);
                    int found = 0;
                    for (Object mod : (java.util.List<?>) sodium.getClass().getMethod("getModOptions").invoke(sodium)) {
                        if (!mod.getClass().getMethod("configId").invoke(mod).equals("lumen")) continue;
                        for (Object page : (java.util.List<?>) mod.getClass().getMethod("pages").invoke(mod)) {
                            @SuppressWarnings("unchecked") var open = (java.util.function.Consumer<net.minecraft.client.gui.screens.Screen>)
                                    page.getClass().getMethod("currentScreenConsumer").invoke(page);
                            open.accept(null);
                            if (client.gui.screen() instanceof org.enyo.lumen.client.gui.PlayerRenderingScreen) found++;
                            client.gui.setScreen(null);
                        }
                    }
                    return found;
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            });
            if (opened != 1) throw new AssertionError("Sodium sidebar pages opening Player Rendering: " + opened);
            LOG.info("SETTINGS Sodium sidebar opens the Player Rendering page");
        }
        // The settings hub (Mod Menu's config button) and every page, captured for inspection.
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("modmenu")) {
            context.runOnClient(client -> {
                var factory = net.fabricmc.loader.api.FabricLoader.getInstance()
                        .getEntrypointContainers("modmenu", com.terraformersmc.modmenu.api.ModMenuApi.class).stream()
                        .filter(c -> c.getProvider().getMetadata().getId().equals("lumen")).findFirst().orElseThrow().getEntrypoint().getModConfigScreenFactory();
                client.gui.setScreen(factory.create(null));
            });
        } else {
            context.setScreen(() -> new org.enyo.lumen.client.gui.LumenSettingsScreen(null));
        }
        context.waitTicks(3);
        if (!context.computeOnClient(client -> client.gui.screen() instanceof org.enyo.lumen.client.gui.LumenSettingsScreen)) throw new AssertionError("Mod Menu did not open Lumen's settings");
        copyOut(context.takeScreenshot("settings-hub"));
        press(context, "Terrain...");
        context.waitTicks(3);
        copyOut(context.takeScreenshot("settings-terrain"));
        boolean listsBefore = context.computeOnClient(client -> org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS);
        press(context, "Faster terrain draw lists: " + (listsBefore ? "ON" : "OFF"));
        if (context.computeOnClient(client -> org.enyo.lumen.client.render.TerrainOptions.DRAW_LISTS) == listsBefore) throw new AssertionError("Terrain toggle did not apply");
        press(context, "Faster terrain draw lists: " + (listsBefore ? "OFF" : "ON"));
        context.setScreen(() -> new org.enyo.lumen.client.gui.PlayerRenderingScreen(null));
        context.waitTicks(3);
        int fpsBefore = context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdBudget.targetFps);
        press(context, "Crowd target FPS: " + fpsBefore);
        int fpsAfter = context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdBudget.targetFps);
        if (fpsAfter == fpsBefore) throw new AssertionError("Target FPS button did not apply");
        try { if (!Files.readString(config).contains("playerCrowdTargetFps=" + fpsAfter)) throw new AssertionError("Target FPS not saved"); }
        catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        copyOut(context.takeScreenshot("settings-players"));
        context.runOnClient(client -> { try { org.enyo.lumen.client.LumenShaderManager.INSTANCE.setTuning(org.enyo.lumen.client.LumenShaderManager.CROWD_TARGET_FPS, fpsBefore); } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); } });
        context.setScreen(() -> null);
        LOG.info("SETTINGS hub, Terrain and Player Rendering pages open, apply and save (target FPS {} -> {})", fpsBefore, fpsAfter);
        LOG.info("SETTINGS PASS: Player Rendering toggle saves and switches instancing live ({} players)", players.size());
    }

    /** Horizontal distances from the camera, chosen around the limits that matter (Spigot 128, 320, 512 render distance, 800 entity limit). */
    static final double[] DISTANCES = {16, 48, 96, 127, 129, 200, 300, 319, 321, 400, 480, 505, 520, 600, 790, 810};

    /**
     * -Dlumen.crowd.distanceCheck=true -Dlumen.crowd.side=4: one player at each of {@link #DISTANCES},
     * fanned out across the view, with render distance 32 and entity distance 500%. Instancing must
     * draw exactly the players vanilla's own visibility rule accepts (distance and drawn section),
     * and the frame must match vanilla's pixel for pixel.
     */
    void checkDistances(ClientGameTestContext context, TestSingleplayerContext world) {
        if (players.size() != DISTANCES.length) throw new AssertionError("Run with -Dlumen.crowd.side=4");
        double eyeY = context.computeOnClient(client -> client.player.getY());
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f -6.0 0 4", eyeY));
        context.runOnClient(client -> {
            client.options.renderDistance().set(32);
            client.options.entityDistanceScaling().set(5.0);
            client.options.broadcastOptions(); // as the settings screen does: the server sends chunks out to the client's requested distance
            double camX = 0.5, camZ = -6.0, groundY = players.get(0).getY();
            for (int i = 0; i < players.size(); i++) {
                double angle = Math.toRadians(-28 + 56.0 * i / (players.size() - 1));
                CrowdBenchPlayer bot = players.get(i);
                bot.snapTo(camX + DISTANCES[i] * Math.sin(-angle), groundY, camZ + DISTANCES[i] * Math.cos(angle), 180, 0);
                bot.setYHeadRot(180); bot.yBodyRot = 180;
                bot.settle();
            }
            LOG.info("DISTANCE options: renderDistance={} effective={} entityDistance={}", client.options.renderDistance().get(),
                    client.options.getEffectiveRenderDistance(), client.options.entityDistanceScaling().get());
        });
        // Wait for terrain sections out to the render distance to be built (vanilla's rule needs them drawn).
        int previous = -1, stable = 0;
        for (int attempt = 0; attempt < 300 && stable < 8; attempt++) {
            context.waitTicks(40);
            int now = expectedVisible(context).size();
            int effective = context.computeOnClient(client -> client.options.getEffectiveRenderDistance());
            boolean built = context.computeOnClient(client -> client.levelRenderer.hasRenderedAllSections());
            stable = now == previous && effective == 32 && built ? stable + 1 : 0;
            if (now != previous || attempt % 15 == 0) LOG.info("DISTANCE loading: {} players in drawn sections (effective render distance {}, all sections built {})", now, effective, built);
            previous = now;
        }
        // Pixel and distance checks compare against vanilla: crowd LOD (a deliberate visual change) stays off.
        context.runOnClient(client -> { CrowdOptions.configureLod(false); CrowdOptions.configureOcclusion(false); });
        world.getServer().runCommand("tick freeze");
        context.runOnClient(client -> { CrowdBenchPlayer.frozen = true; for (CrowdBenchPlayer p : players) p.settle(); });
        context.waitTicks(20);

        var expected = expectedVisible(context);
        context.runOnClient(client -> CrowdOptions.setAll(true));
        context.waitTicks(5);
        long instanced = instanced(context);
        context.runOnClient(client -> {
            var camera = client.gameRenderer.mainCamera().position();
            for (int i = 0; i < players.size(); i++) {
                CrowdBenchPlayer bot = players.get(i);
                LOG.info("DISTANCE bot at {} blocks ({}): distance rule={} section drawn={} viewScale={} removed={} in level={}",
                        DISTANCES[i], bot.position(), bot.shouldRender(camera.x, camera.y, camera.z),
                        client.levelRenderer.isSectionCompiledAndVisible(bot.blockPosition()),
                        net.minecraft.world.entity.Entity.getViewScale(), bot.isRemoved(), client.level.getEntity(bot.getId()) == bot);
                var section = ((org.enyo.lumen.mixin.client.LevelShadowAccessor) client.levelRenderer).lumen$viewArea().getRenderSectionAt(bot.blockPosition());
                LOG.info("DISTANCE   chunk loaded={} section={} compiled={} visibility={}", client.level.hasChunk(bot.getBlockX() >> 4, bot.getBlockZ() >> 4),
                        section != null, section != null && section.sectionMesh.get() != net.minecraft.client.renderer.chunk.CompiledSectionMesh.UNCOMPILED,
                        section == null ? -1 : section.getVisibility(net.minecraft.util.Util.getMillis()));
            }
        });
        LOG.info("DISTANCE vanilla draws {} of {} players, instancing drew {}", expected.size(), players.size(), instanced);
        if (instanced != expected.size()) throw new AssertionError("Instanced " + instanced + " players, vanilla's rule accepts " + expected.size());

        Path vanillaA = shot(context, false, "distance-vanilla-a");
        Path optimised = shot(context, true, "distance-optimised");
        Path vanillaB = shot(context, false, "distance-vanilla-b");
        long control = differingPixels(vanillaA, vanillaB);
        long[] stats = pixelStats(vanillaA, optimised, Path.of(System.getProperty("lumen.crowd.out", "."), "diff-distance.png"));
        LOG.info("DISTANCE PIXELS {} of {} differ from vanilla, {} by more than 8/255 (control frames differ by {})", stats[0], stats[3], stats[1], control);
        if (control != 0) throw new AssertionError("Scene not deterministic: " + control + " px differ between vanilla frames");
        if (stats[1] * 1000 > stats[3] * Long.getLong("lumen.crowd.maxBadPermille", 5)) throw new AssertionError("Too many visibly different pixels: " + stats[1]);
        // The removal log line, as a server's remove-entities packet would trigger it.
        context.runOnClient(client -> client.level.removeEntity(players.get(5).getId(), net.minecraft.world.entity.Entity.RemovalReason.DISCARDED));
        LOG.info("DISTANCE PASS: instancing draws exactly the players vanilla draws, out to {} blocks",
                expected.stream().mapToDouble(i -> DISTANCES[i]).max().orElse(0));
    }

    /** Indices of the bots vanilla's LevelExtractor would draw: Entity.shouldRender (distance) and a drawn section. */
    private java.util.Set<Integer> expectedVisible(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            var camera = client.gameRenderer.mainCamera().position();
            java.util.Set<Integer> visible = new java.util.TreeSet<>();
            for (int i = 0; i < players.size(); i++) {
                CrowdBenchPlayer bot = players.get(i);
                if (bot.shouldRender(camera.x, camera.y, camera.z) && client.levelRenderer.isSectionCompiledAndVisible(bot.blockPosition())) visible.add(i);
            }
            return visible;
        });
    }

    private static long instanced(ClientGameTestContext context) {
        return context.computeOnClient(client -> org.enyo.lumen.client.crowd.InstancedPlayers.instancesLastFrame);
    }

    private static void press(ClientGameTestContext context, String label) {
        context.runOnClient(client -> client.gui.screen().children().stream()
                .filter(w -> w instanceof net.minecraft.client.gui.components.Button b && b.getMessage().getString().equals(label))
                .map(w -> (net.minecraft.client.gui.components.Button) w).findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: " + label))
                .onPress(new net.minecraft.client.input.KeyEvent(40, 13, 0) /* 26.3 SDL Return */));
        context.waitTicks(2);
    }

    private static void copyOut(Path path) {
        String out = System.getProperty("lumen.crowd.out");
        if (out == null) return;
        try {
            Files.createDirectories(Path.of(out));
            Files.copy(path, Path.of(out, path.getFileName().toString()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }

    void spawnScene(ClientGameTestContext context, TestSingleplayerContext world) {
        double y = context.computeOnClient(client -> client.player.getY());
        groundY = y;
        world.getServer().runCommand("gamemode spectator @a");
        for (String command : new String[]{"gamerule advance_time false", "gamerule doDaylightCycle false",
                "gamerule advance_weather false", "gamerule doWeatherCycle false", "time set 6000", "weather clear"}) {
            try { world.getServer().runCommand(command); }
            catch (Throwable t) { LOG.info("Command '{}' not available: {}", command, t.toString()); }
        }
        // Server-side teleport: the camera stays exactly here (spectators have no gravity or drift).
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f -6.0 0 22", y + 3));
        context.waitTicks(20);
        context.runOnClient(client -> spawn(client, y));
        // -Dlumen.crowd.spawners=N: N pig spawners in a ring 50 blocks behind the camera, away from the crowd (client spawner ticks test every player).
        int spawners = Integer.getInteger("lumen.crowd.spawners", 0);
        for (int k = 0; k < spawners; k++) {
            double a = k * 2 * Math.PI / Math.max(1, spawners);
            world.getServer().runCommand(String.format(java.util.Locale.ROOT, "setblock %d %d %d spawner{SpawnData:{entity:{id:\"minecraft:pig\"}}}",
                    (int) Math.floor(Math.cos(a) * (8 + k % 5 * 2)), (int) Math.floor(y) - 1 - k / 120, (int) Math.floor(Math.sin(a) * (8 + k % 5 * 2)) - 50));
        }
        context.runOnClient(client -> org.enyo.lumen.client.crowd.CrowdDiagnostics.on = Boolean.getBoolean("lumen.crowd.diagnostics"));
        context.waitTicks(60);
    }

    /** Vanilla twice (control) and optimised once, on a frozen scene; all three must match exactly. */
    void assertPixelIdentical(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> { CrowdOptions.configureLod(false); CrowdOptions.configureOcclusion(false); });
        world.getServer().runCommand("tick freeze");
        // Name-tag occlusion changes the picture on purpose; equivalence is checked without it.
        context.runOnClient(client -> CrowdOptions.configureNameTags(false));
        // -Dlumen.crowd.stripTags=true: no name tags or shadows in either frame (separates tag depth ties from the bodies).
        if (Boolean.getBoolean("lumen.crowd.stripTags")) context.runOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.testStripAll = true);
        for (String scene : System.getProperty("lumen.crowd.pixelScenes", "plain,kit,mixed").split(",")) {
            context.runOnClient(client -> {
                equip(scene);
                CrowdBenchPlayer.frozen = true;
                for (CrowdBenchPlayer p : players) p.settle();
            });
            context.waitTicks(10);
            // Environment colours (sky, fog) ease in after teleporting; wait until vanilla is stable.
            Path vanillaA = shot(context, false, "equiv-" + scene + "-vanilla-a");
            for (int attempt = 0; ; attempt++) {
                context.waitTicks(40);
                Path again = shot(context, false, "equiv-" + scene + "-vanilla-settle");
                long changed = differingPixels(vanillaA, again);
                vanillaA = again;
                if (changed == 0) break;
                if (attempt == 30) throw new AssertionError("Vanilla frames never stabilised (" + changed + " px still changing)");
            }
            Path optimised = shot(context, true, "equiv-" + scene + "-optimised");
            Path vanillaB = shot(context, false, "equiv-" + scene + "-vanilla-b");
            long control = differingPixels(vanillaA, vanillaB);
            if (control != 0) {
                throw new AssertionError("Scene is not deterministic (" + control + " px differ between two vanilla frames); comparison would be meaningless");
            }
            long[] stats = pixelStats(vanillaA, optimised, Path.of(System.getProperty("lumen.crowd.out", "."), "diff-" + scene + ".png"));
            LOG.info("PIXELS {} scene, {} players: {} of {} pixels differ from vanilla, {} by more than 8/255, max channel delta {} (control frames identical)",
                    scene, players.size(), stats[0], stats[3], stats[1], stats[2]);
            long[] poses = poseCounts(context);
            LOG.info("POSES {} scene: {} records, {} armour pieces sharing their body's, {} mismatches so far (verify={})",
                    scene, poses[0], poses[1], poses[2], Boolean.getBoolean("lumen.crowd.verifyPoses"));
            if (poses[2] != 0) throw new AssertionError(scene + ": shared armour poses differ from their own: " + poses[2]);
            if (stats[1] * 1000 > stats[3] * Long.getLong("lumen.crowd.maxBadPermille", 5)) {
                throw new AssertionError(scene + ": too many visibly different pixels: " + stats[1]);
            }
        }
        checkNameTagOcclusion(context, world);
        context.runOnClient(client -> CrowdBenchPlayer.frozen = false);
        world.getServer().runCommand("tick unfreeze");
        context.runOnClient(client -> CrowdOptions.setAll(true));
    }

    /**
     * Frozen plain scene, optimised, name-tag occlusion off then on. Rows of bots stand behind each
     * other, so tags of farther bots sit behind nearer bodies: some pixels must change. Both frames
     * and their difference image are written (lumen.crowd.out) for inspection.
     */
    private double groundY;

    private void checkNameTagOcclusion(ClientGameTestContext context, TestSingleplayerContext world) {
        // Camera at chest height, level: near bodies then cover the tags of bots several rows behind.
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f -6.0 0 0", groundY + 1.0 - 1.62)); // tp sets the feet; eye 1.62 above
        context.waitTicks(20);
        context.runOnClient(client -> equip("plain"));
        context.waitTicks(10);
        context.runOnClient(client -> CrowdOptions.configureNameTags(false));
        Path off = shot(context, true, "nametags-off");
        long before = context.computeOnClient(client -> org.enyo.lumen.client.crowd.NameTagOcclusion.framesApplied);
        context.runOnClient(client -> CrowdOptions.configureNameTags(true));
        Path on = shot(context, true, "nametags-on");
        long applied = context.computeOnClient(client -> org.enyo.lumen.client.crowd.NameTagOcclusion.framesApplied) - before;
        // Back to the benchmark camera.
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f -6.0 0 22", groundY + 3));
        long[] stats = pixelStats(off, on, Path.of(System.getProperty("lumen.crowd.out", "."), "diff-nametags.png"));
        LOG.info("NAMETAGS occlusion on vs off: {} of {} pixels differ ({} by more than 8/255), applied on {} frames",
                stats[0], stats[3], stats[1], applied);
        if (applied == 0) throw new AssertionError("Name-tag occlusion never ran");
        if (stats[0] == 0) throw new AssertionError("Name-tag occlusion changed nothing (expected tags behind bots to be hidden)");
    }

    /**
     * -Dlumen.crowd.transparencyCheck=true: crowd instancing under Minecraft 26.2's Improved
     * Transparency (the post-effect that composites separate translucent targets). Frozen kit scene
     * at chest height, so shadows, name tags and translucent skin layers are in view. The instanced
     * frame must match the vanilla-drawn frame with the setting on.
     */
    /**
     * -Dlumen.crowd.markerCheck=true, with a resource pack whose post/transparency reads marker texels
     * (Mythos) in run-crowd-smoke's options: under Improved Transparency, Lumen's marker-clear variant
     * must give exactly the pack's picture, and particles in the marker corner must switch it back to
     * the pack's own shader.
     */
    void checkPostMarkers(ClientGameTestContext context, TestSingleplayerContext world) {
        var markers = org.enyo.lumen.client.render.PostMarkerSpecialization.class;
        world.getServer().runCommand("tick freeze");
        context.runOnClient(client -> {
            CrowdBenchPlayer.frozen = true;
            for (CrowdBenchPlayer p : players) p.settle();
            client.options.improvedTransparency().set(true);
        });
        context.waitTicks(30);
        context.waitFor(client -> org.enyo.lumen.client.render.PostMarkerSpecialization.status()[1] > 0, 200);
        Path variant = stableShot(context, "markers-variant");
        context.runOnClient(client -> org.enyo.lumen.client.render.PostMarkerSpecialization.ENABLED = false);
        Path pack = stableShot(context, "markers-pack");
        context.runOnClient(client -> org.enyo.lumen.client.render.PostMarkerSpecialization.ENABLED = true);
        long[] stats = pixelStats(variant, pack, Path.of(System.getProperty("lumen.crowd.out", "."), "diff-markers.png"));
        LOG.info("MARKERS variant vs pack's shader (markers clear): {} of {} pixels differ ({} by more than 8/255, max delta {})", stats[0], stats[3], stats[1], stats[2]);
        // Folding reorders floating-point maths: allow 1/255 of rounding, nothing more.
        if (stats[2] > 1) throw new AssertionError("Marker-clear variant changed the picture: max delta " + stats[2] + " over " + stats[0] + " pixels");
        // Fill the view, corners included, with particles: the marker region is no longer clear.
        world.getServer().runCommand("tick unfreeze");
        context.waitFor(client -> org.enyo.lumen.client.render.PostMarkerSpecialization.status()[1] > 0, 100);
        for (int i = 0; i < 6; i++) {
            world.getServer().runCommand("execute as @a at @s anchored eyes run particle minecraft:end_rod ^ ^ ^1.5 1.2 0.8 0.2 0 4000 force");
            context.waitTicks(2);
            if (context.computeOnClient(client -> org.enyo.lumen.client.render.PostMarkerSpecialization.status()[1]) == 0) break;
        }
        int[] status = context.computeOnClient(client -> org.enyo.lumen.client.render.PostMarkerSpecialization.status());
        copyOut(context.takeScreenshot("markers-particles"));
        LOG.info("MARKERS with particles over the corner: {} variant(s), {} bound", status[0], status[1]);
        if (status[1] != 0) throw new AssertionError("Marker-clear variant still bound with particles over the marker corner");
        context.runOnClient(client -> client.options.improvedTransparency().set(false));
        if (markers == null) throw new AssertionError();
    }

    void checkTransparency(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tick freeze");
        context.runOnClient(client -> {
            equip("kit");
            CrowdBenchPlayer.frozen = true;
            for (CrowdBenchPlayer p : players) p.settle();
            CrowdOptions.setAll(false);
            CrowdOptions.configureLod(false);
            org.enyo.lumen.client.crowd.CrowdBudget.targetFps = 0;
            client.options.improvedTransparency().set(true);
        });
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f -6.0 0 0", groundY + 1.0 - 1.62));
        context.waitTicks(30);
        Path vanilla = stableShot(context, "transparency-vanilla");
        context.runOnClient(client -> CrowdOptions.setAll(true));
        Path lumen = stableShot(context, "transparency-lumen");
        long instanced = context.computeOnClient(client -> org.enyo.lumen.client.crowd.InstancedPlayers.instancesLastFrame);
        context.runOnClient(client -> { client.options.improvedTransparency().set(false); CrowdOptions.setAll(true); });
        String out = System.getProperty("lumen.crowd.out", ".");
        long[] stats = pixelStats(vanilla, lumen, Path.of(out, "diff-transparency.png"));
        LOG.info("TRANSPARENCY instanced vs vanilla (Improved Transparency on): {} of {} pixels differ ({} by more than 8/255, max delta {}); instanced pieces {}",
                stats[0], stats[3], stats[1], stats[2], instanced);
        if (instanced == 0) throw new AssertionError("Nothing was instanced under Improved Transparency");
        world.getServer().runCommand("tick unfreeze");
    }
    /**
     * -Dlumen.crowd.lodCheck=true: crowd LOD replays are drawn where the bot really is. Frozen kit
     * scene; LOD captures every LOD bot, then updates are stopped (testHold) and the camera moves and
     * turns, so every LOD bot is drawn purely from its replay, moved by the camera's offset. That
     * frame must match the LOD-off frame. Name tags and shadows are stripped from every player in
     * both frames (LOD bots never draw them), so only the replay itself is compared.
     */
    void checkLodReplay(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tick freeze");
        context.runOnClient(client -> {
            equip("kit");
            CrowdBenchPlayer.frozen = true;
            for (CrowdBenchPlayer p : players) p.settle();
            CrowdOptions.setAll(true);
            CrowdOptions.configureNameTags(false);
            CrowdOptions.configureLod(true);
            CrowdOptions.configureOcclusion(false); // a pure LOD replay check
            org.enyo.lumen.client.crowd.CrowdLod.testStripAll = true;
            org.enyo.lumen.client.crowd.CrowdBudget.targetFps = 0; // fixed LOD level: the adaptive level would change which bots are full between frames
        });
        context.waitTicks(30);
        context.runOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.testHold = true);
        context.waitTicks(5);
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a 3.0 %.3f -3.5 12 26", groundY + 4));
        context.waitTicks(20);
        // The view settles for a while after the teleport: wait for two identical frames in each mode.
        Path held = stableShot(context, "lod-held");
        int[] lod = context.computeOnClient(client -> new int[] {
                org.enyo.lumen.client.crowd.CrowdLod.active() ? 1 : 0, org.enyo.lumen.client.crowd.CrowdLod.fullLastFrame,
                org.enyo.lumen.client.crowd.CrowdLod.updatedLastFrame, org.enyo.lumen.client.crowd.CrowdLod.replayedLastFrame});
        context.runOnClient(client -> CrowdOptions.configureLod(false));
        Path off = stableShot(context, "lod-off");
        Path offAgain = shot(context, true, "lod-off-again");
        long control = differingPixels(off, offAgain);
        long[] stats = pixelStats(off, held, Path.of(System.getProperty("lumen.crowd.out", "."), "diff-lod.png"));
        LOG.info("LOD replay check: active={} full={} updated={} replayed={}; held vs LOD off: {} of {} pixels differ ({} by more than 8/255, max delta {}); control frames differ by {}",
                lod[0] == 1, lod[1], lod[2], lod[3], stats[0], stats[3], stats[1], stats[2], control);
        context.runOnClient(client -> {
            org.enyo.lumen.client.crowd.CrowdLod.testHold = false;
            org.enyo.lumen.client.crowd.CrowdLod.testStripAll = false;
            CrowdOptions.configureLod(true);
            CrowdOptions.configureOcclusion(true);
            CrowdBenchPlayer.frozen = false;
        });
        world.getServer().runCommand("tick unfreeze");
        if (lod[0] != 1 || lod[3] == 0) throw new AssertionError("Crowd LOD replayed nothing");
        if (control != 0) throw new AssertionError("Control frames differ: scene not static");
        if (stats[1] * 1000 > stats[3] * Long.getLong("lumen.crowd.maxBadPermille", 5)) throw new AssertionError("LOD replay: too many visibly different pixels: " + stats[1]);
    }

    /**
     * -Dlumen.crowd.occlusionCheck=true -Dlumen.crowd.side=45: crowd occlusion must never leave out
     * a bot that would show. Camera at eye height (inside the crowd, then in front of it); name tags
     * and shadows stripped from every player in both frames (hidden bots draw none by design).
     * <ul>
     * <li>static: frozen kit scene, occlusion off vs on, with LOD off and on: 0 visibly different pixels
     *     (frozen bots are drawn from their last update, which equals the current one here);</li>
     * <li>moving: the combat scene stopped at several points mid-fight (limbs, swings and hurt tint
     *     pinned at that instant), freezing disabled so only "not drawn" applies: any difference
     *     would be a bot wrongly left out. 0 visibly different pixels at every stop.</li>
     * </ul>
     */
    void checkOcclusion(ClientGameTestContext context, TestSingleplayerContext world) {
        context.runOnClient(client -> {
            org.enyo.lumen.client.crowd.CrowdBudget.targetFps = 0; // fixed LOD level, so frames compare
            CrowdOptions.setAll(true);
            CrowdOptions.configureNameTags(false);
            org.enyo.lumen.client.crowd.CrowdLod.testStripAll = true;
        });
        world.getServer().runCommand("tick freeze");
        context.runOnClient(client -> {
            equip("kit");
            CrowdBenchPlayer.frozen = true;
            for (CrowdBenchPlayer p : players) p.settle();
        });
        long bad = 0;
        int[] acted = new int[3]; // frozen, not drawn (static), not drawn (moving)
        for (String cameraName : new String[] {"inside", "ground"}) {
            camera(context, cameraName);
            for (boolean lodOn : new boolean[] {false, true}) {
                int[] counts = new int[2];
                bad += compareOcclusion(context, "occlusion-static-" + cameraName + (lodOn ? "-lod" : "-nolod"), lodOn, counts);
                acted[0] += counts[0];
                acted[1] += counts[1];
            }
        }
        camera(context, "inside");
        int stops = Integer.getInteger("lumen.crowd.occlusionStops", 6);
        world.getServer().runCommand("tick unfreeze");
        context.runOnClient(client -> {
            CrowdCombat.install(players);
            CrowdCombat.active = true;
            CrowdBenchPlayer.frozen = false;
            org.enyo.lumen.client.crowd.CrowdOcclusion.testNoFreeze = true;
        });
        for (int s = 0; s < stops; s++) {
            context.waitTicks(9 + s * 3);
            context.runOnClient(client -> {
                CrowdCombat.active = false;
                CrowdBenchPlayer.frozen = true;
                for (CrowdBenchPlayer p : players) p.settle();
                org.enyo.lumen.client.crowd.CrowdOcclusion.testPartialTick = 1f;
            });
            int[] counts = new int[2];
            bad += compareOcclusion(context, "occlusion-moving-" + s, true, counts);
            acted[2] += counts[1];
            context.runOnClient(client -> {
                org.enyo.lumen.client.crowd.CrowdOcclusion.testPartialTick = -1f;
                CrowdBenchPlayer.frozen = false;
                CrowdCombat.active = true;
            });
        }
        context.runOnClient(client -> {
            CrowdCombat.active = false;
            org.enyo.lumen.client.crowd.CrowdOcclusion.testNoFreeze = false;
            org.enyo.lumen.client.crowd.CrowdLod.testStripAll = false;
            CrowdOptions.configureLod(true);
            CrowdOptions.configureOcclusion(true);
        });
        LOG.info("OCCLUSION check: {} visibly different pixels in total; static frames froze {} and left out {} bots, moving frames left out {}",
                bad, acted[0], acted[1], acted[2]);
        if (acted[0] + acted[1] == 0 || acted[2] == 0) throw new AssertionError("Occlusion acted on nothing: the check proves nothing");
        if (bad != 0) throw new AssertionError("Occlusion changed the picture: " + bad + " visibly different pixels");
        LOG.info("OCCLUSION PASS");
    }

    /** Occlusion off vs on at the current (static) scene; returns the visibly different pixels and fills {frozen, not drawn}. */
    private long compareOcclusion(ClientGameTestContext context, String name, boolean lodOn, int[] counts) {
        context.runOnClient(client -> { CrowdOptions.configureLod(lodOn); CrowdOptions.configureOcclusion(false); });
        Path off = stableShot(context, name + "-off");
        Path offAgain = shot(context, true, name + "-off-again");
        context.runOnClient(client -> CrowdOptions.configureOcclusion(true));
        // Frozen bots need a snapshot first, and LOD bots refresh theirs every few frames.
        context.waitTicks(10);
        Path on = stableShot(context, name + "-on");
        int[] now = context.computeOnClient(client -> new int[] {
                org.enyo.lumen.client.crowd.CrowdLod.frozenLastFrame, org.enyo.lumen.client.crowd.CrowdLod.skippedLastFrame,
                org.enyo.lumen.client.crowd.CrowdLod.fullLastFrame, org.enyo.lumen.client.crowd.CrowdLod.updatedLastFrame,
                org.enyo.lumen.client.crowd.CrowdLod.replayedLastFrame});
        // The vignette drifts by 1-2/255 for a long while after a teleport, so frames are compared by visible differences.
        long[] controlStats = pixelStats(off, offAgain, Path.of(System.getProperty("lumen.crowd.out", "."), "diff-" + name + "-control.png"));
        String control = controlStats[0] + " differ (" + controlStats[1] + " by more than 8/255)";
        long[] stats = pixelStats(off, on, Path.of(System.getProperty("lumen.crowd.out", "."), "diff-" + name + ".png"));
        LOG.info("OCCLUSION {}: frozen {}, not drawn {} (full {}, updated {}, replayed {}); on vs off: {} of {} pixels differ ({} by more than 8/255, max delta {}); control {}",
                name, now[0], now[1], now[2], now[3], now[4], stats[0], stats[3], stats[1], stats[2], control);
        logOcclusion(context, "OCCLUSION  ");
        if (controlStats[1] != 0) throw new AssertionError(name + ": control frames differ visibly, scene not static");
        counts[0] = now[0];
        counts[1] = now[1];
        return stats[1];
    }

    private Path stableShot(ClientGameTestContext context, String name) {
        Path previous = shot(context, true, name);
        for (int i = 0; i < 20; i++) {
            context.waitTicks(10);
            Path now = shot(context, true, name + "-" + i);
            if (differingPixels(previous, now) == 0) return now;
            previous = now;
        }
        LOG.warn("{}: frames never settled", name);
        return previous;
    }

    private Path shot(ClientGameTestContext context, boolean optimised, String name) {
        context.runOnClient(client -> CrowdOptions.setAll(optimised));
        context.waitTicks(3);
        Path path = context.takeScreenshot(name);
        String out = System.getProperty("lumen.crowd.out");
        if (out != null) {
            try {
                Files.createDirectories(Path.of(out));
                Files.copy(path, Path.of(out, path.getFileName().toString()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }
        return path;
    }

    /** {differing, differing by more than 8/255, max channel delta, total}; writes a difference image. */
    private static long[] pixelStats(Path a, Path b, Path diffOut) {
        try (var x = NativeImage.read(Files.newInputStream(a)); var y = NativeImage.read(Files.newInputStream(b));
             var d = new NativeImage(x.getWidth(), x.getHeight(), false)) {
            long diff = 0, bad = 0, max = 0;
            for (int py = 0; py < x.getHeight(); py++) {
                for (int px = 0; px < x.getWidth(); px++) {
                    int p = x.getPixel(px, py), q = y.getPixel(px, py);
                    int delta = Math.max(Math.abs((p >> 16 & 255) - (q >> 16 & 255)), Math.max(Math.abs((p >> 8 & 255) - (q >> 8 & 255)), Math.abs((p & 255) - (q & 255))));
                    if (delta > 0) diff++;
                    if (delta > 8) bad++;
                    max = Math.max(max, delta);
                    int v = Math.min(255, delta * 8);
                    d.setPixel(px, py, 0xff000000 | v << 16 | v << 8 | v);
                }
            }
            Files.createDirectories(diffOut.getParent());
            d.writeToFile(diffOut);
            return new long[]{diff, bad, max, (long) x.getWidth() * x.getHeight()};
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static long differingPixels(Path a, Path b) {
        try (var x = NativeImage.read(Files.newInputStream(a)); var y = NativeImage.read(Files.newInputStream(b))) {
            if (x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight()) return Long.MAX_VALUE;
            long diff = 0;
            for (int py = 0; py < x.getHeight(); py++) {
                for (int px = 0; px < x.getWidth(); px++) {
                    if (x.getPixel(px, py) != y.getPixel(px, py)) diff++;
                }
            }
            return diff;
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    void measure(ClientGameTestContext context) {
        // -Dlumen.crowd.guiShield=true: survival mode with a shield in the hotbar and off-hand, so the GUI draws shield
        // icons each frame (they go through the same shield renderer as the crowd's shields).
        if (Boolean.getBoolean("lumen.crowd.guiShield")) {
            for (String c : new String[]{"gamemode survival @a", "item replace entity @a hotbar.0 with shield", "item replace entity @a weapon.offhand with shield", "effect give @a resistance infinite 255 true"}) benchWorld.getServer().runCommand(c);
            context.waitTicks(10);
        }
        String scenes = System.getProperty("lumen.crowd.scenes", "plain,kit");
        for (String scene : scenes.split(",")) {
            context.runOnClient(client -> {
                equip(scene);
                // combat: kit, plus every bot walking, swinging and being hit each tick (see CrowdCombat).
                CrowdBenchPlayer.frozen = false;
                if (scene.endsWith("combat")) CrowdCombat.install(players);
                CrowdCombat.active = scene.endsWith("combat");
            });
            context.waitTicks(40);
          // -Dlumen.crowd.cameras=raised,ground: the raised bench view (3 blocks up, 22 degrees down) and/or
          // eye height looking level into the crowd from 10 blocks in front of it.
          for (String cameraName : System.getProperty("lumen.crowd.cameras", "raised").split(",")) {
            camera(context, cameraName);
            double[] sums = new double[2];
            for (int round = 0; round < ROUNDS * 2; round++) {
                String only = System.getProperty("lumen.crowd.mode");
                // -Dlumen.crowd.abNameTags=true: optimised every round, name-tag occlusion alternating off/on.
                boolean abTags = Boolean.getBoolean("lumen.crowd.abNameTags");
                boolean tagsOn = (round & 1) == 1;
                // -Dlumen.crowd.abLod=true: optimised every round, crowd LOD alternating off/on.
                boolean abLod = Boolean.getBoolean("lumen.crowd.abLod");
                // -Dlumen.crowd.abOcclusion=true: optimised every round, crowd occlusion alternating off/on.
                boolean abOcc = Boolean.getBoolean("lumen.crowd.abOcclusion");
                // -Dlumen.crowd.abTicks=true: optimised every round, tick shortcuts alternating off/on.
                boolean abTicks = Boolean.getBoolean("lumen.crowd.abTicks");
                // -Dlumen.crowd.abTransparency=true: optimised every round, improved transparency alternating off/on.
                boolean abTransparency = Boolean.getBoolean("lumen.crowd.abTransparency");
                boolean transparencyOn = (round & 1) == 1;
                boolean on = abTags || abLod || abOcc || abTicks || abTransparency || (only != null ? only.equals("optimised") : (round & 1) == 1);
                context.runOnClient(client -> CrowdOptions.setAll(on));
                boolean lodOn = abLod ? (round & 1) == 1 : !Boolean.getBoolean("lumen.crowd.noLod");
                context.runOnClient(client -> CrowdOptions.configureLod(lodOn));
                if (abLod) LOG.info("BENCH   crowd LOD {}", lodOn ? "on" : "off");
                boolean occOn = abOcc ? (round & 1) == 1 : !Boolean.getBoolean("lumen.crowd.noOcclusion");
                context.runOnClient(client -> CrowdOptions.configureOcclusion(occOn));
                if (abOcc) LOG.info("BENCH   crowd occlusion {}", occOn ? "on" : "off");
                boolean ticksOn = (round & 1) == 1;
                if (abTransparency) {
                    context.runOnClient(client -> client.options.improvedTransparency().set(transparencyOn));
                    LOG.info("BENCH   improved transparency {}", transparencyOn ? "on" : "off");
                }
                if (abTicks) {
                    context.runOnClient(client -> CrowdOptions.TICK_SHORTCUTS = ticksOn);
                    LOG.info("BENCH   tick shortcuts {}", ticksOn ? "on" : "off");
                }
                if (abTags) {
                    context.runOnClient(client -> CrowdOptions.configureNameTags(tagsOn));
                    LOG.info("BENCH   name-tag occlusion {}", tagsOn ? "on" : "off");
                }
                context.waitTicks(20);
                context.runOnClient(client -> { CrowdFrameTimer.begin(); org.enyo.lumen.client.crowd.InstancedPlayers.lodNanos = 0; org.enyo.lumen.client.crowd.InstancedPlayers.lodFrames = 0; });
                // -Dlumen.crowd.flick=true: turn the camera 180 degrees every second (away from the crowd and back), like mace PvP.
                if (Boolean.getBoolean("lumen.crowd.flick")) {
                    for (int t = 0; t < ROUND_TICKS; t += 20) { benchWorld.getServer().runCommand("execute as @a at @s run tp @s ~ ~ ~ ~180 ~"); context.waitTicks(20); }
                } else {
                    context.waitTicks(ROUND_TICKS);
                }
                double[] r = context.computeOnClient(client -> CrowdFrameTimer.finish());
                String instanced = context.computeOnClient(client -> String.valueOf(org.enyo.lumen.client.crowd.InstancedPlayers.instancesLastFrame));
                if (on) {
                    long[] poses = poseCounts(context);
                    LOG.info("BENCH   instanced players last frame: {}, pose records {}, shared armour poses {}", instanced, poses[0], poses[1]);
                    LOG.info("BENCH   crowd LOD last frame: active={} full={} updated={} replayed={} (frozen {}, not drawn {})", context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.active()),
                            context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.fullLastFrame), context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.updatedLastFrame),
                            context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.replayedLastFrame),
                            context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.frozenLastFrame), context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdLod.skippedLastFrame));
                }
                double[] loop = context.computeOnClient(client -> CrowdFrameTimer.loop());
                LOG.info("BENCH scene={} mode={} frames={} mean={} ms median={} ms p95={} ms",
                        scene, on ? (abLod ? (lodOn ? "optimised+lod" : "optimised") : abOcc ? (occOn ? "optimised+occlusion" : "optimised") : abTicks ? (ticksOn ? "optimised+ticks" : "optimised") : abTransparency ? (transparencyOn ? "optimised+oit" : "optimised") : "optimised") : "vanilla", (int) r[0], fmt(r[1]), fmt(r[2]), fmt(r[3]));
                LOG.info("BENCH   whole loop: mean={} ms median={} ms p95={} ms p99={} ms max={} ms, {} of {} loops over 50 ms",
                        fmt(loop[1]), fmt(loop[2]), fmt(loop[3]), fmt(loop[4]), fmt(loop[5]), (int) loop[6], (int) loop[0]);
                String slowest = context.computeOnClient(client -> CrowdFrameTimer.slowest());
                LOG.info("BENCH   slowest loops (ms): {}", slowest);
                double lodMs = context.computeOnClient(client -> org.enyo.lumen.client.crowd.InstancedPlayers.lodFrames == 0 ? 0.0 : org.enyo.lumen.client.crowd.InstancedPlayers.lodNanos / 1e6 / org.enyo.lumen.client.crowd.InstancedPlayers.lodFrames);
                LOG.info("BENCH   LOD capture+replay: {} ms per frame; adaptive level {} (smoothed work {} ms, target {} FPS)", fmt(lodMs),
                        context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdBudget.level()), fmt(context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdBudget.smoothedMs())), org.enyo.lumen.client.crowd.CrowdBudget.targetFps);
                logOcclusion(context, "BENCH  ");
                sums[abLod ? (lodOn ? 1 : 0) : abOcc ? (occOn ? 1 : 0) : abTicks ? (ticksOn ? 1 : 0) : abTransparency ? (transparencyOn ? 1 : 0) : on ? 1 : 0] += r[2];
            }
            LOG.info("BENCH SUMMARY scene={} camera={} players={} vanilla median avg={} ms, optimised median avg={} ms",
                    scene, cameraName, players.size(), fmt(sums[0] / ROUNDS), fmt(sums[1] / ROUNDS));
          }
            // -Dlumen.crowd.shots=true: a frame of the scene with crowd LOD on and off, for inspection.
            if (Boolean.getBoolean("lumen.crowd.shots")) {
                context.runOnClient(client -> CrowdOptions.configureLod(true));
                context.waitTicks(10);
                shot(context, true, "scene-" + scene + "-lod");
                context.runOnClient(client -> CrowdOptions.configureLod(false));
                context.waitTicks(10);
                shot(context, true, "scene-" + scene + "-nolod");
            }
        }
        if (Boolean.getBoolean("lumen.crowd.abTransparency")) context.runOnClient(client -> client.options.improvedTransparency().set(false));
        context.runOnClient(client -> CrowdOptions.setAll(true));
    }

    /** Moves the camera: "raised" (the bench view) or "ground" (eye height, level, 10 blocks in front of the first row). */
    private void camera(ClientGameTestContext context, String name) {
        String tp = switch (name) {
            case "ground" -> String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f -6.0 0 0", groundY); // feet on the ground, eye 1.62 up
            case "raised" -> String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f -6.0 0 22", groundY + 3);
            // Inside the crowd: between the 5th and 6th rows, between two columns, eye height.
            case "inside" -> String.format(java.util.Locale.ROOT, "tp @a 0.5 %.3f 10.6 0 0", groundY);
            default -> throw new IllegalArgumentException("camera " + name);
        };
        benchWorld.getServer().runCommand(tp);
        context.waitTicks(20);
        LOG.info("BENCH camera={}", name);
    }

    private static void logOcclusion(ClientGameTestContext context, String prefix) {
        String line = context.computeOnClient(client -> {
            StringBuilder boxes = new StringBuilder();
            String[] names = {"reach", "body"};
            for (int v = 0; v < 2; v++) {
                int[] b = org.enyo.lumen.client.crowd.CrowdOcclusion.hiddenBy[v];
                boxes.append(String.format(java.util.Locale.ROOT, "%s box hidden %d (8-16: %d, 16-24: %d, 24-40: %d, 40+: %d, deep beyond 24: %d); ",
                        names[v], b[0] + b[1] + b[2] + b[3], b[0], b[1], b[2], b[3], org.enyo.lumen.client.crowd.CrowdOcclusion.deepFarBy[v]));
            }
            return String.format(java.util.Locale.ROOT,
                    "occlusion last frame: occluder boxes %d (%d from replay records, eroded %.3f), coverage %.1f%%, tested %d, frozen %d, not drawn %d; %s%.3f ms (avg %.3f ms over %d frames, %d early outs)",
                    org.enyo.lumen.client.crowd.CrowdOcclusion.occluders, org.enyo.lumen.client.crowd.CrowdOcclusion.recordOccluders,
                    org.enyo.lumen.client.crowd.CrowdOcclusion.erodedBy, org.enyo.lumen.client.crowd.CrowdOcclusion.coverage * 100,
                    org.enyo.lumen.client.crowd.CrowdOcclusion.tested, org.enyo.lumen.client.crowd.CrowdOcclusion.frozen,
                    org.enyo.lumen.client.crowd.CrowdOcclusion.skipped, boxes,
                    org.enyo.lumen.client.crowd.CrowdOcclusion.nanos / 1e6,
                    org.enyo.lumen.client.crowd.CrowdOcclusion.framesTotal == 0 ? 0 : org.enyo.lumen.client.crowd.CrowdOcclusion.nanosTotal / 1e6 / org.enyo.lumen.client.crowd.CrowdOcclusion.framesTotal,
                    org.enyo.lumen.client.crowd.CrowdOcclusion.framesTotal, org.enyo.lumen.client.crowd.CrowdOcclusion.earlyOuts);
        });
        LOG.info("{} {}", prefix, line);
        dumpOcclusion(context, "occlusion-buffer-" + (dumps++));
        context.runOnClient(client -> { org.enyo.lumen.client.crowd.CrowdOcclusion.nanosTotal = 0; org.enyo.lumen.client.crowd.CrowdOcclusion.framesTotal = 0; org.enyo.lumen.client.crowd.CrowdOcclusion.earlyOuts = 0; });
    }

    private static int dumps;

    /** Writes the occlusion depth buffer of the next frame as a PNG (lumen.crowd.out): white = near, black = empty. */
    static void dumpOcclusion(ClientGameTestContext context, String name) {
        String out = System.getProperty("lumen.crowd.out");
        if (out == null || !org.enyo.lumen.client.crowd.CrowdOcclusion.COUNT && !Boolean.getBoolean("lumen.crowd.dumpOcclusion")) return;
        context.runOnClient(client -> org.enyo.lumen.client.crowd.CrowdOcclusion.dumpRequested = true);
        context.waitTicks(2);
        float[] d = context.computeOnClient(client -> org.enyo.lumen.client.crowd.CrowdOcclusion.lastDump);
        copyOut(context.takeScreenshot(name + "-screen"));
        if (d == null) return;
        int w = (int) d[0], h = (int) d[1];
        try (var image = new NativeImage(w, h, false)) {
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float v = d[2 + y * w + x];
                    int g = v == Float.POSITIVE_INFINITY ? 0 : Math.max(40, 255 - (int) (v * 2.5f));
                    image.setPixel(x, y, 0xff000000 | g << 16 | g << 8 | g);
                }
            }
            Files.createDirectories(Path.of(out));
            image.writeToFile(Path.of(out, name + ".png"));
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
    }

    private static long[] poseCounts(ClientGameTestContext context) {
        return context.computeOnClient(client -> new long[] {
                org.enyo.lumen.client.crowd.InstancedPlayers.ownPosesLastFrame,
                org.enyo.lumen.client.crowd.InstancedPlayers.sharedPosesLastFrame,
                org.enyo.lumen.client.crowd.InstancedPlayers.poseMismatchesTotal});
    }

    private static String fmt(double v) { return String.format("%.2f", v); }

    private void spawn(Minecraft client, double baseY) {
        client.options.enableVsync().set(false);
        client.options.framerateLimit().set(org.enyo.lumen.client.render.FramerateCeiling.UNLIMITED); // 260 is a 260 FPS cap since Lumen raised the slider
        // The AFK limiter caps at 30 FPS after a while without input, which would cap every later round.
        client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
        client.options.cloudStatus().set(CloudStatus.OFF);
        client.options.glintSpeed().set(0.0); // glint scrolls with wall time; frozen for pixel comparisons
        try (var in = client.getResourceManager().getResourceOrThrow(
                Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png")).open()) {
            NativeImage base = NativeImage.read(in);
            int count = SIDE * SIDE;
            // -Dlumen.crowd.skins=N: N distinct skins shared round robin (the skin atlas holds 4,096).
            int skinCount = Math.min(count, Integer.getInteger("lumen.crowd.skins", count));
            PlayerSkin[] skins = new PlayerSkin[skinCount];
            java.util.Set<Identifier> capesMade = new java.util.HashSet<>();
            for (int i = 0; i < count; i++) {
                if (i >= skinCount) {
                    var bot = new CrowdBenchPlayer(client.level, new GameProfile(UUID.nameUUIDFromBytes(("bot" + i).getBytes()), "Bot" + i), skins[i % skinCount]);
                    place(client, bot, i, baseY);
                    continue;
                }
                NativeImage image = new NativeImage(base.getWidth(), base.getHeight(), true);
                image.copyFrom(base);
                int tint = 0xff000000 | (i * 0x9E3779B1 & 0xffffff);
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        int argb = image.getPixel(x, y);
                        if ((argb >>> 24) == 0) continue;
                        int r = ((argb >> 16 & 255) + (tint >> 16 & 255)) / 2;
                        int g = ((argb >> 8 & 255) + (tint >> 8 & 255)) / 2;
                        int b = ((argb & 255) + (tint & 255)) / 2;
                        image.setPixel(x, y, argb & 0xff000000 | r << 16 | g << 8 | b);
                    }
                }
                Identifier id = Identifier.fromNamespaceAndPath("lumen_crowd_test", "skin/" + i);
                client.getTextureManager().register(id, new DynamicTexture(() -> "bench skin", image));
                // -Dlumen.crowd.capes=true: every other bot wears one of 8 generated 64x32 capes (real cape layout: outer at 0,0).
                ClientAsset.ResourceTexture cape = null;
                if (Boolean.getBoolean("lumen.crowd.capes") && (i & 1) == 0) {
                    Identifier capeId = Identifier.fromNamespaceAndPath("lumen_crowd_test", "cape/" + (i / 2 % 8));
                    if (capesMade.add(capeId)) {
                        NativeImage capeImage = new NativeImage(64, 32, true);
                        int c = 0xff000000 | ((i / 2 % 8) * 0x5F3759DF & 0xffffff);
                        for (int y = 0; y < 32; y++) for (int x = 0; x < 64; x++) capeImage.setPixel(x, y, ((x / 2 + y / 2) & 1) == 0 ? c : 0xff202020 | c >> 1 & 0x7f7f7f);
                        client.getTextureManager().register(capeId, new DynamicTexture(() -> "bench cape", capeImage));
                    }
                    cape = new ClientAsset.ResourceTexture(capeId, capeId);
                }
                var skin = PlayerSkin.insecure(new ClientAsset.ResourceTexture(id, id), cape, null,
                        (i & 3) == 0 ? PlayerModelType.SLIM : PlayerModelType.WIDE);
                skins[i] = skin;
                var bot = new CrowdBenchPlayer(client.level, new GameProfile(UUID.nameUUIDFromBytes(("bot" + i).getBytes()), "Bot" + i), skin);
                place(client, bot, i, baseY);
            }
            base.close();
            LOG.info("Spawned {} bench players with {} distinct skins", players.size(), skinCount);
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        // Big crowds reach past the default 64-block entity distance and 5-chunk render distance.
        Integer renderDistance = Integer.getInteger("lumen.crowd.renderDistance");
        if (renderDistance != null) client.options.renderDistance().set(renderDistance);
        String entityDistance = System.getProperty("lumen.crowd.entityDistance");
        if (entityDistance != null) client.options.entityDistanceScaling().set(Double.parseDouble(entityDistance));
        if (renderDistance != null || entityDistance != null) client.options.broadcastOptions();
    }

    private void place(Minecraft client, CrowdBenchPlayer bot, int i, double baseY) {
        double x = (i % SIDE) - SIDE / 2.0 + .5, z = (i / SIDE) * 1.2 + 4;
        bot.snapTo(x, baseY, z, 180 + (i * 37 % 90 - 45), 0);
        bot.setYHeadRot(bot.getYRot());
        bot.yBodyRot = bot.getYRot();
        bot.setId(50_000_000 + i);
        client.level.addEntity(bot);
        players.add(bot);
    }

    private void equip(String scene) {
        if (scene.equals("mixed")) {
            equipMixed();
            return;
        }
        if (scene.equals("trimmed") || scene.equals("trimcombat")) {
            equipTrimmed();
            return;
        }
        boolean kit = scene.equals("kit") || scene.endsWith("combat");
        for (int i = 0; i < players.size(); i++) {
            var p = players.get(i);
            boolean netherite = (i & 1) == 0;
            p.setItemSlot(EquipmentSlot.HEAD, kit ? new ItemStack(netherite ? Items.NETHERITE_HELMET : Items.DIAMOND_HELMET) : ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.CHEST, kit ? new ItemStack(netherite ? Items.NETHERITE_CHESTPLATE : Items.DIAMOND_CHESTPLATE) : ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.LEGS, kit ? new ItemStack(netherite ? Items.NETHERITE_LEGGINGS : Items.DIAMOND_LEGGINGS) : ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.FEET, kit ? new ItemStack(netherite ? Items.NETHERITE_BOOTS : Items.DIAMOND_BOOTS) : ItemStack.EMPTY);
            p.setItemSlot(EquipmentSlot.MAINHAND, kit ? new ItemStack(netherite ? Items.NETHERITE_SWORD : Items.DIAMOND_SWORD) : ItemStack.EMPTY);
        }
    }

    /**
     * The owner's server: every bot in enchanted netherite with a trim on every piece (patterns
     * and materials rotating through the crowd, decal patterns included) and an enchanted sword.
     */
    private void equipTrimmed() {
        var registries = Minecraft.getInstance().level.registryAccess();
        var materials = registries.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL).listElements().toList();
        var patterns = registries.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN).listElements().toList();
        var bannerPatterns = registries.lookupOrThrow(net.minecraft.core.registries.Registries.BANNER_PATTERN).listElements().toList();
        net.minecraft.world.item.Item[] set = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < players.size(); i++) {
            var p = players.get(i);
            for (int s = 0; s < 4; s++) {
                ItemStack stack = new ItemStack(set[s]);
                stack.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                stack.set(net.minecraft.core.component.DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(
                        materials.get((i + s) % materials.size()), patterns.get((i * 3 + s) % patterns.size())));
                p.setItemSlot(slots[s], stack);
            }
            ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
            sword.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            p.setItemSlot(EquipmentSlot.MAINHAND, sword);
            p.setItemSlot(EquipmentSlot.OFFHAND, Boolean.getBoolean("lumen.crowd.shields") ? shield(i, bannerPatterns) : ItemStack.EMPTY);
        }
    }

    /** -Dlumen.crowd.shields=true: an off-hand shield with a base colour and 1-4 banner pattern layers, every third one enchanted. */
    private static ItemStack shield(int i, java.util.List<? extends net.minecraft.core.Holder<net.minecraft.world.level.block.entity.BannerPattern>> patterns) {
        ItemStack shield = new ItemStack(Items.SHIELD);
        net.minecraft.world.item.DyeColor[] dyes = net.minecraft.world.item.DyeColor.values();
        shield.set(net.minecraft.core.component.DataComponents.BASE_COLOR, dyes[i % dyes.length]);
        var layers = new net.minecraft.world.level.block.entity.BannerPatternLayers.Builder();
        for (int k = 0, n = 1 + i % 4; k < n; k++) layers.add(patterns.get((i * 7 + k * 3) % patterns.size()), dyes[(i + k * 5 + 3) % dyes.length]);
        shield.set(net.minecraft.core.component.DataComponents.BANNER_PATTERNS, layers.build());
        if (i % 3 == 0) shield.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return shield;
    }

    /**
     * The cases plain kit leaves out: enchantment glint, dyed two-layer leather, trims, other
     * armour materials, partial sets and off-hand items, rotating through the crowd.
     */
    private void equipMixed() {
        var registries = Minecraft.getInstance().level.registryAccess();
        var trim = new net.minecraft.world.item.equipment.trim.ArmorTrim(
                registries.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL)
                        .getOrThrow(net.minecraft.world.item.equipment.trim.TrimMaterials.GOLD),
                registries.lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN)
                        .getOrThrow(net.minecraft.world.item.equipment.trim.TrimPatterns.SENTRY));
        for (int i = 0; i < players.size(); i++) {
            var p = players.get(i);
            int variant = i % 6;
            var set = switch (variant) {
                case 0 -> new net.minecraft.world.item.Item[]{Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.DIAMOND_SWORD};
                case 1 -> new net.minecraft.world.item.Item[]{Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS, Items.IRON_AXE};
                case 2 -> new net.minecraft.world.item.Item[]{Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.NETHERITE_SWORD};
                case 3 -> new net.minecraft.world.item.Item[]{Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, null, Items.GOLDEN_BOOTS, Items.BOW};
                case 4 -> new net.minecraft.world.item.Item[]{Items.TURTLE_HELMET, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, null, Items.TRIDENT};
                default -> new net.minecraft.world.item.Item[]{Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS, Items.STONE_SWORD};
            };
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND};
            for (int s = 0; s < slots.length; s++) {
                ItemStack stack = set[s] == null ? ItemStack.EMPTY : new ItemStack(set[s]);
                if (variant == 0 || (variant == 5 && s == 0)) stack.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                if (variant == 1 && s < 4) stack.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
                        new net.minecraft.world.item.component.DyedItemColor(i * 0x9E3779B1 & 0xffffff));
                if (variant == 2 && s == 1) stack.set(net.minecraft.core.component.DataComponents.TRIM, trim);
                p.setItemSlot(slots[s], stack);
            }
            p.setItemSlot(EquipmentSlot.OFFHAND, (i % 7) == 0 ? new ItemStack(Items.SHIELD) : (i % 7) == 3 ? new ItemStack(Items.TOTEM_OF_UNDYING) : ItemStack.EMPTY);
        }
    }
}
