package org.enyo.lumen.client.dev;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.enyo.lumen.client.LumenClient;

/**
 * -Dlumen.realWorldBench=true: frame times in a normal generated singleplayer world for several
 * resource-pack sets, switched in game (one launch, same world, same view). Meant to run with the
 * owner's own mods and options copied into the run directory, so it sees what they see.
 *
 * -Dlumen.real.sets=none;file/a;file/a,file/b  pack sets, lowest priority first ("none" = vanilla only)
 * -Dlumen.real.window=2560x1440, -Dlumen.real.ticks=200 (per sample), -Dlumen.real.rounds=2
 */
final class RealWorldPackBench {
    void runTest(ClientGameTestContext context) {
        String window = System.getProperty("lumen.real.window", "2560x1440");
        int ww = Integer.parseInt(window.split("x")[0]), wh = Integer.parseInt(window.split("x")[1]);
        int ticks = Integer.getInteger("lumen.real.ticks", 200), rounds = Integer.getInteger("lumen.real.rounds", 2);
        String[] sets = System.getProperty("lumen.real.sets", "none").split(";");
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(c -> {
            if (!moving || c.player == null) return;
            c.player.getAbilities().flying = true;
            c.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            c.player.setPos(c.player.getX() + move, c.player.getY(), c.player.getZ());
        });
        context.runOnClient(c -> {
            c.options.enableVsync().set(false);
            c.options.framerateLimit().set(org.enyo.lumen.client.render.FramerateCeiling.UNLIMITED);
            c.getWindow().setWindowed(ww, wh);
            c.framebufferSizeChanged();
        });
        var builder = context.worldBuilder();
        builder.adjustSettings(s -> {
            s.setSeed("lumen-real-world");
            s.setWorldType(new net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.WorldTypeEntry(
                    s.getSettings().worldgenLoadContext().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_PRESET)
                            .getOrThrow(net.minecraft.world.level.levelgen.presets.WorldPresets.NORMAL)));
        });
        try (var world = builder.create()) {
            // Fabric's game tests force render distance 5; -Dlumen.real.renderDistance puts the owner's back (32).
            int rd = Integer.getInteger("lumen.real.renderDistance", 32);
            context.runOnClient(c -> { c.options.renderDistance().set(rd); c.options.broadcastOptions(); });
            world.getServer().runOnServer(server -> {
                server.getPlayerList().setViewDistance(rd);
                var commands = server.getCommands();
                var source = server.createCommandSourceStack();
                for (String cmd : new String[]{"time set noon", "weather clear", "gamerule advance_time false", "gamerule advance_weather false",
                        "gamemode creative @a", "spreadplayers 0 0 0 1 false @a"}) commands.performPrefixedCommand(source, cmd);
            });
            world.getConnection().waitForClientboundPackets();
            context.waitTicks(20);
            world.getServer().runOnServer(server -> {
                var p = server.getPlayerList().getPlayers().getFirst();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),
                        String.format(java.util.Locale.ROOT, "tp @a %.1f %.1f %.1f 0 10", p.getX(), p.getY() + 12, p.getZ()));
                p.setNoGravity(true);
            });
            world.getConnection().waitForChunksRender(false);
            context.waitTicks(Integer.getInteger("lumen.real.warmup", 100));
            LumenClient.LOGGER.info("REAL_BENCH window {}x{} renderDistance {} improvedTransparency {} packsAvailable {}",
                    context.computeOnClient(c -> c.gameRenderer.mainRenderTarget().width), context.computeOnClient(c -> c.gameRenderer.mainRenderTarget().height), rd,
                    context.computeOnClient(c -> c.options.improvedTransparency().get()),
                    context.computeOnClient(c -> String.join(",", c.getResourcePackRepository().getAvailableIds())));
            double[][] medians = new double[sets.length][rounds];
            String[] loadedPacks = {null};
            for (int round = 0; round < rounds; round++) {
                for (int i = 0; i < sets.length; i++) {
                    // A set is "packs|key=value|...": packs "none" or file/a,file/b; keys rd (render distance),
                    // win (WxH), it (improved transparency 0/1). Unlisted keys go back to the launch values.
                    String[] parts = sets[i].split("\\|");
                    String set = parts[0];
                    int setRd = rd, setW = ww, setH = wh;
                    boolean setIt = true, setFs = false;
                    double setMove = 0;
                    java.util.Map<String, String> opts = new java.util.LinkedHashMap<>();
                    for (int k = 1; k < parts.length; k++) {
                        String[] kv = parts[k].split("=");
                        switch (kv[0]) {
                            case "rd" -> setRd = Integer.parseInt(kv[1]);
                            case "win" -> { setW = Integer.parseInt(kv[1].split("x")[0]); setH = Integer.parseInt(kv[1].split("x")[1]); }
                            case "it" -> setIt = kv[1].equals("1");
                            // fs=1: fullscreen at the monitor's own mode (what the owner plays); win is then ignored.
                            case "fs" -> setFs = kv[1].equals("1");
                            // move=<blocks per tick>: fly east while measuring, so chunks keep loading (22 blocks/s ~ 1.1)
                            case "move" -> setMove = Double.parseDouble(kv[1]);
                            // o.<Options method>=value, e.g. o.textureFiltering=0 (enum ordinal), o.entityShadows=false
                            default -> { if (!kv[0].startsWith("o.")) throw new IllegalArgumentException("set option " + kv[0]); opts.put(kv[0].substring(2), kv[1]); }
                        }
                    }
                    // Options this set doesn't name go back to their launch values.
                    context.runOnClient(c -> {
                        for (var e : LAUNCH.entrySet()) if (!opts.containsKey(e.getKey())) setOption(c, e.getKey(), e.getValue());
                        for (var e : opts.entrySet()) { LAUNCH.putIfAbsent(e.getKey(), getOption(c, e.getKey())); setOption(c, e.getKey(), e.getValue()); }
                    });
                    int fRd = setRd, fW = setW, fH = setH;
                    boolean fIt = setIt, fFs = setFs;
                    context.runOnClient(c -> {
                        if (c.options.renderDistance().get() != fRd) { c.options.renderDistance().set(fRd); c.options.broadcastOptions(); }
                        if (c.options.improvedTransparency().get() != fIt) c.options.improvedTransparency().set(fIt);
                        if (c.getWindow().isFullscreen() != fFs) {
                            // Entering fullscreen from a smaller window kept that size (1920x1080 after a win=1920x1080 set).
                            if (fFs) { c.getWindow().setWindowed(ww, wh); c.framebufferSizeChanged(); }
                            c.getWindow().toggleFullScreen(); c.options.fullscreen().set(fFs); }
                        if (!fFs && (c.gameRenderer.mainRenderTarget().width != fW || c.gameRenderer.mainRenderTarget().height != fH)) { c.getWindow().setWindowed(fW, fH); c.framebufferSizeChanged(); }
                    });
                    context.waitFor(c -> fFs ? c.getWindow().isFullscreen() : c.gameRenderer.mainRenderTarget().width == fW, 200);
                    if (fFs) context.waitTicks(40);
                    world.getServer().runOnServer(server -> server.getPlayerList().setViewDistance(fRd));
                    move = setMove;
                    if (set.equals(loadedPacks[0])) {
                        world.getConnection().waitForChunksRender(false);
                        context.waitTicks(60);
                        medians[i][round] = measure(context, sets[i], ticks);
                        continue;
                    }
                    loadedPacks[0] = set;
                    List<String> ids = new ArrayList<>(List.of("vanilla"));
                    if (!set.equals("none")) ids.addAll(List.of(set.split(",")));
                    var reload = context.computeOnClient(c -> {
                        var repo = c.getResourcePackRepository();
                        // Keep the mods' built-in packs; replace only the file/ and server/ ones.
                        List<String> selected = new ArrayList<>();
                        for (String id : repo.getSelectedIds()) if (!id.startsWith("file/") && !id.equals("vanilla")) selected.add(id);
                        selected.addAll(0, ids);
                        for (String id : ids) if (!repo.getAvailableIds().contains(id)) throw new AssertionError("pack not found: " + id);
                        repo.setSelected(selected);
                        return c.reloadResourcePacks();
                    });
                    context.waitFor(c -> reload.isDone(), 2400);
                    reload.join();
                    context.waitFor(c -> c.gui.overlay() == null, 2400);
                    world.getConnection().waitForChunksRender(false);
                    context.waitTicks(60);
                    medians[i][round] = measure(context, sets[i], ticks);
                }
            }
            for (int i = 0; i < sets.length; i++) {
                double sum = 0;
                for (double m : medians[i]) sum += m;
                LumenClient.LOGGER.info("REAL_BENCH SUMMARY set={} loop median avg={} ms (~{} FPS)", sets[i], f(sum / rounds), Math.round(1000 / (sum / rounds)));
            }
            // Closing the world deadlocks in fabric-client-gametest (the render thread joins IntegratedServer.halt
            // while the server parks in ThreadingImpl.enterPhase). Results are logged: stop here.
            LumenClient.LOGGER.info("REAL_BENCH DONE");
            org.apache.logging.log4j.LogManager.shutdown();
            Runtime.getRuntime().halt(0);
        }
    }

    /** Times {@code ticks} ticks of frames; logs them and returns the whole-loop median in ms. */
    private static double measure(ClientGameTestContext context, String label, int ticks) {
        // -Dlumen.real.jfr=<file>: a Java Flight Recorder capture of the first measured set, for CPU hotspots.
        String jfr = System.getProperty("lumen.real.jfr");
        jdk.jfr.Recording recording = null;
        if (jfr != null && !jfrDone) {
            jfrDone = true;
            try {
                recording = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
                recording.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(1));
                recording.enable("jdk.NativeMethodSample").withPeriod(java.time.Duration.ofMillis(1));
                recording.enable("lumen.SlowLoop");
                recording.setDestination(java.nio.file.Path.of(jfr));
                recording.start();
            } catch (Exception e) { throw new RuntimeException(e); }
        }
        long[] gcBefore = gc();
        context.runOnClient(c -> { CrowdFrameTimer.begin(); moving = move > 0; });
        if (GpuPassTimings.ENABLED) context.runOnClient(c -> { GpuPassTimings.reset(); FramePhaseTimings.reset(); });
        context.waitTicks(ticks);
        context.runOnClient(c -> moving = false);
        long[] gcAfter = gc();
        if (recording != null) {
            try { recording.stop(); recording.close(); } catch (Exception e) { throw new RuntimeException(e); }
            LumenClient.LOGGER.info("REAL_BENCH jfr saved to {}", jfr);
        }
        double[] r = context.computeOnClient(c -> CrowdFrameTimer.finish());
        double[] loop = context.computeOnClient(c -> CrowdFrameTimer.loop());
        LumenClient.LOGGER.info("REAL_BENCH   target {}x{} fullscreen {}", context.computeOnClient(c -> c.gameRenderer.mainRenderTarget().width), context.computeOnClient(c -> c.gameRenderer.mainRenderTarget().height), context.computeOnClient(c -> c.getWindow().isFullscreen()));
        LumenClient.LOGGER.info("REAL_BENCH set={} frames={} frame median={} ms p95={} | loop mean={} ms median={} ms p95={} ms p99={} ms (~{} FPS)",
                label, (int) loop[0], f(r[2]), f(r[3]), f(loop[1]), f(loop[2]), f(loop[3]), f(loop[4]), Math.round(1000 / loop[1]));
        // Background work that competes with the frame: chunk meshing/uploads (Sodium's section stats) and the server tick.
        LumenClient.LOGGER.info("REAL_BENCH   loaded: {} | server tick {} ms | process CPU {}%",
                context.computeOnClient(c -> c.level == null ? "-" : c.level.getChunkSource().getLoadedChunksCount() + " client chunks"),
                context.computeOnClient(c -> c.getSingleplayerServer() == null ? "-" : f(c.getSingleplayerServer().getAverageTickTimeNanos() / 1e6)),
                Math.round(((com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean()).getProcessCpuLoad() * 100));
        LumenClient.LOGGER.info("REAL_BENCH   worst loop {} ms | 1% low ~{} FPS | gc {} collections {} ms | slowest {}",
                f(loop[5]), Math.round(1000 / loop[4]), gcAfter[0] - gcBefore[0], gcAfter[1] - gcBefore[1], CrowdFrameTimer.slowest());
        if (GpuPassTimings.ENABLED) for (String line : context.computeOnClient(c -> GpuPassTimings.report())) LumenClient.LOGGER.info("REAL_BENCH   gpu {}", line);
        if (FramePhaseTimings.ENABLED) for (String line : context.computeOnClient(c -> FramePhaseTimings.report())) LumenClient.LOGGER.info("REAL_BENCH   cpu {}", line);
        return loop[2];
    }

    private static volatile double move;
    private static volatile boolean moving;

    /** {collections, milliseconds} over all collectors so far. */
    private static long[] gc() {
        long n = 0, ms = 0;
        for (var bean : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
            n += Math.max(0, bean.getCollectionCount());
            ms += Math.max(0, bean.getCollectionTime());
        }
        return new long[]{n, ms};
    }

    private static boolean jfrDone;
    private static final java.util.Map<String, String> LAUNCH = new java.util.HashMap<>();

    @SuppressWarnings("unchecked")
    private static net.minecraft.client.OptionInstance<Object> option(net.minecraft.client.Minecraft c, String name) {
        try {
            return (net.minecraft.client.OptionInstance<Object>) c.options.getClass().getMethod(name).invoke(c.options);
        } catch (ReflectiveOperationException e) { throw new IllegalArgumentException("no option " + name, e); }
    }

    private static String getOption(net.minecraft.client.Minecraft c, String name) {
        Object v = option(c, name).get();
        return v instanceof Enum<?> en ? String.valueOf(en.ordinal()) : String.valueOf(v);
    }

    private static void setOption(net.minecraft.client.Minecraft c, String name, String value) {
        var o = option(c, name);
        Object cur = o.get();
        Object v;
        if (cur instanceof Boolean) v = Boolean.parseBoolean(value);
        else if (cur instanceof Integer) v = Integer.parseInt(value);
        else if (cur instanceof Double) v = Double.parseDouble(value);
        else if (cur instanceof Enum<?> en) v = en.getDeclaringClass().getEnumConstants()[Integer.parseInt(value)];
        else throw new IllegalArgumentException("option type " + cur.getClass());
        if (!v.equals(cur)) { o.set(v); LumenClient.LOGGER.info("REAL_BENCH option {} {} -> {}", name, cur, v); }
    }

    private static String f(double v) { return String.format(java.util.Locale.ROOT, "%.2f", v); }
}
