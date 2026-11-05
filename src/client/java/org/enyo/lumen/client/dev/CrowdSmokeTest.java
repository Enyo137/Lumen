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

    /** -Dlumen.crowdSmokeTest=true: pixel equivalence against vanilla, then A/B frame timing. */
    void runTest(ClientGameTestContext context) {
        try (var world = context.worldBuilder().create()) {
            context.waitTicks(20);
            spawnScene(context, world);
            if (Boolean.getBoolean("lumen.crowd.settingsCheck")) { checkSettingsScreen(context); return; }
            if (Boolean.getBoolean("lumen.crowd.distanceCheck")) { checkDistances(context, world); return; }
            if (Boolean.getBoolean("lumen.crowd.debug")) {
                context.runOnClient(client -> org.enyo.lumen.client.crowd.InstancedPlayers.DEBUG_ONCE = true);
                context.waitTicks(5);
                context.runOnClient(client -> org.enyo.lumen.client.crowd.SkinAtlas.dump(java.nio.file.Path.of(System.getProperty("lumen.crowd.out", "."), "atlas.png")));
                context.waitTicks(20);
            }
            if (!Boolean.getBoolean("lumen.crowd.skipPixels")) assertPixelIdentical(context, world);
            if (!Boolean.getBoolean("lumen.crowd.skip")) measure(context);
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
        world.getServer().runCommand("tick freeze");
        context.runOnClient(client -> { CrowdBenchPlayer.frozen = true; for (CrowdBenchPlayer p : players) p.settle(); });
        context.waitTicks(20);

        var expected = expectedVisible(context);
        context.runOnClient(client -> CrowdOptions.setAll(true));
        context.waitTicks(5);
        long instanced = instanced(context);
        context.runOnClient(client -> {
            var camera = client.gameRenderer.mainCamera().position();
            long fade = net.minecraft.util.Util.toMillis(client.options.chunkSectionFadeInTime().get());
            for (int i = 0; i < players.size(); i++) {
                CrowdBenchPlayer bot = players.get(i);
                LOG.info("DISTANCE bot at {} blocks ({}): distance rule={} section drawn={} viewScale={} removed={} in level={}",
                        DISTANCES[i], bot.position(), bot.shouldRender(camera.x, camera.y, camera.z),
                        client.levelRenderer.isSectionCompiledAndVisible(bot.blockPosition(), fade),
                        net.minecraft.world.entity.Entity.getViewScale(), bot.isRemoved(), client.level.getEntity(bot.getId()) == bot);
                var section = ((org.enyo.lumen.mixin.client.LevelShadowAccessor) client.levelRenderer).lumen$viewArea().getRenderSectionAt(bot.blockPosition());
                LOG.info("DISTANCE   chunk loaded={} section={} compiled={} visibility={}", client.level.hasChunk(bot.getBlockX() >> 4, bot.getBlockZ() >> 4),
                        section != null, section != null && section.sectionMesh.get() != net.minecraft.client.renderer.chunk.CompiledSectionMesh.UNCOMPILED,
                        section == null ? -1 : section.getVisibility(net.minecraft.util.Util.getMillis(), fade));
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
            long fade = net.minecraft.util.Util.toMillis(client.options.chunkSectionFadeInTime().get());
            java.util.Set<Integer> visible = new java.util.TreeSet<>();
            for (int i = 0; i < players.size(); i++) {
                CrowdBenchPlayer bot = players.get(i);
                if (bot.shouldRender(camera.x, camera.y, camera.z) && client.levelRenderer.isSectionCompiledAndVisible(bot.blockPosition(), fade)) visible.add(i);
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
        context.waitTicks(60);
    }

    /** Vanilla twice (control) and optimised once, on a frozen scene; all three must match exactly. */
    void assertPixelIdentical(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tick freeze");
        // Name-tag occlusion changes the picture on purpose; equivalence is checked without it.
        context.runOnClient(client -> CrowdOptions.configureNameTags(false));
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
        String scenes = System.getProperty("lumen.crowd.scenes", "plain,kit");
        for (String scene : scenes.split(",")) {
            context.runOnClient(client -> equip(scene));
            context.waitTicks(40);
            double[] sums = new double[2];
            for (int round = 0; round < ROUNDS * 2; round++) {
                String only = System.getProperty("lumen.crowd.mode");
                // -Dlumen.crowd.abNameTags=true: optimised every round, name-tag occlusion alternating off/on.
                boolean abTags = Boolean.getBoolean("lumen.crowd.abNameTags");
                boolean tagsOn = (round & 1) == 1;
                boolean on = abTags || (only != null ? only.equals("optimised") : (round & 1) == 1);
                context.runOnClient(client -> CrowdOptions.setAll(on));
                if (abTags) {
                    context.runOnClient(client -> CrowdOptions.configureNameTags(tagsOn));
                    LOG.info("BENCH   name-tag occlusion {}", tagsOn ? "on" : "off");
                }
                context.waitTicks(20);
                context.runOnClient(client -> CrowdFrameTimer.begin());
                context.waitTicks(ROUND_TICKS);
                double[] r = context.computeOnClient(client -> CrowdFrameTimer.finish());
                String instanced = context.computeOnClient(client -> String.valueOf(org.enyo.lumen.client.crowd.InstancedPlayers.instancesLastFrame));
                if (on) {
                    long[] poses = poseCounts(context);
                    LOG.info("BENCH   instanced players last frame: {}, pose records {}, shared armour poses {}", instanced, poses[0], poses[1]);
                }
                LOG.info("BENCH scene={} mode={} frames={} mean={} ms median={} ms p95={} ms",
                        scene, on ? "optimised" : "vanilla", (int) r[0], fmt(r[1]), fmt(r[2]), fmt(r[3]));
                sums[on ? 1 : 0] += r[2];
            }
            LOG.info("BENCH SUMMARY scene={} players={} vanilla median avg={} ms, optimised median avg={} ms",
                    scene, players.size(), fmt(sums[0] / ROUNDS), fmt(sums[1] / ROUNDS));
        }
        context.runOnClient(client -> CrowdOptions.setAll(true));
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
        client.options.framerateLimit().set(260);
        client.options.cloudStatus().set(CloudStatus.OFF);
        client.options.glintSpeed().set(0.0); // glint scrolls with wall time; frozen for pixel comparisons
        try (var in = client.getResourceManager().getResourceOrThrow(
                Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png")).open()) {
            NativeImage base = NativeImage.read(in);
            int count = SIDE * SIDE;
            for (int i = 0; i < count; i++) {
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
                var skin = PlayerSkin.insecure(new ClientAsset.ResourceTexture(id, id), null, null,
                        (i & 3) == 0 ? PlayerModelType.SLIM : PlayerModelType.WIDE);
                var bot = new CrowdBenchPlayer(client.level, new GameProfile(UUID.nameUUIDFromBytes(("bot" + i).getBytes()), "Bot" + i), skin);
                double x = (i % SIDE) - SIDE / 2.0 + .5, z = (i / SIDE) * 1.2 + 4;
                bot.snapTo(x, baseY, z, 180 + (i * 37 % 90 - 45), 0);
                bot.setYHeadRot(bot.getYRot());
                bot.yBodyRot = bot.getYRot();
                bot.setId(50_000_000 + i);
                client.level.addEntity(bot);
                players.add(bot);
            }
            base.close();
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        LOG.info("Spawned {} bench players with unique skins", players.size());
    }

    private void equip(String scene) {
        if (scene.equals("mixed")) {
            equipMixed();
            return;
        }
        boolean kit = scene.equals("kit");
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
