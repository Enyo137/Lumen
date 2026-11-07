package org.enyo.lumen.client.crowd;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;

/**
 * Exact, faster {@code EntityGetter.hasNearbyAlivePlayer} for client spawner ticks. Every spawner
 * near the camera asks each tick whether any player is within its range, and vanilla answers by
 * testing every player in the level: with 2,000 players and a few dozen spawners that is ~100k
 * distance tests per tick on the render thread.
 *
 * <p>While the client ticks block entities, nothing moves players, so they are bucketed once by
 * 16-block column and each query runs vanilla's exact test (no spectators, still alive, squared
 * distance below range squared) on the players in the columns the range can reach only. The
 * candidates are a superset of the players in range, so the answer is the same.
 */
public final class NearbyPlayers {
    private static final int SHIFT = 4;
    private static final Long2ObjectOpenHashMap<ArrayList<Player>> CELLS = new Long2ObjectOpenHashMap<>();
    private static final ArrayList<ArrayList<Player>> FREE = new ArrayList<>();
    private static boolean ticking, built;
    private static List<? extends Player> source;
    /** Below this many players vanilla's loop is already cheap. */
    static final int MIN_PLAYERS = Integer.getInteger("lumen.crowd.spawnerGridMin", 64);

    /** Client Level.tickBlockEntities start / end. */
    public static void beginBlockEntities(List<? extends Player> players) {
        ticking = CrowdOptions.TICK_SHORTCUTS && players.size() >= MIN_PLAYERS;
        built = false;
        source = players;
    }

    public static void endBlockEntities() {
        ticking = false;
        if (built) {
            for (ArrayList<Player> cell : CELLS.values()) { cell.clear(); FREE.add(cell); }
            CELLS.clear();
            built = false;
        }
        source = null;
    }

    /** -1 when the fast path doesn't apply (vanilla runs), else 0 / 1. */
    public static int query(double x, double y, double z, double range) {
        if (!ticking || range < 0) return -1;
        if (!built) build();
        double r2 = range * range;
        int x0 = (int) Math.floor(x - range) >> SHIFT, x1 = (int) Math.floor(x + range) >> SHIFT;
        int z0 = (int) Math.floor(z - range) >> SHIFT, z1 = (int) Math.floor(z + range) >> SHIFT;
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                ArrayList<Player> cell = CELLS.get(key(cx, cz));
                if (cell == null) continue;
                for (int i = 0, n = cell.size(); i < n; i++) {
                    Player p = cell.get(i);
                    if (EntitySelector.NO_SPECTATORS.test(p) && EntitySelector.LIVING_ENTITY_STILL_ALIVE.test(p)
                            && p.distanceToSqr(x, y, z) < r2) return 1;
                }
            }
        }
        return 0;
    }

    private static void build() {
        for (Player p : source) {
            long k = key((int) Math.floor(p.getX()) >> SHIFT, (int) Math.floor(p.getZ()) >> SHIFT);
            ArrayList<Player> cell = CELLS.get(k);
            if (cell == null) CELLS.put(k, cell = FREE.isEmpty() ? new ArrayList<>() : FREE.removeLast());
            cell.add(p);
        }
        built = true;
    }

    private static long key(int cx, int cz) { return (long) cx << 32 | (cz & 0xFFFFFFFFL); }

    private NearbyPlayers() {}
}
