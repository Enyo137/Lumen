package org.enyo.lumen.client.render;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;

/** Shares vanilla base light samples among particles in one extraction. */
public final class ParticleLightCache {
    public static final int UNAVAILABLE = -1;
    private static final int MAX_SAMPLES = 4096;
    private static final ThreadLocal<ParticleLightCache> LOCAL = ThreadLocal.withInitial(ParticleLightCache::new);
    private final Long2IntOpenHashMap samples = new Long2IntOpenHashMap();
    private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
    private ClientLevel level;
    private long lastPosition;
    private int lastLight = UNAVAILABLE;

    private ParticleLightCache() { samples.defaultReturnValue(UNAVAILABLE); }

    public static ParticleLightCache begin(ClientLevel level) {
        ParticleLightCache cache = LOCAL.get();
        if (level == null || cache.level != null) return null;
        cache.level = level;
        return cache;
    }

    public void end() {
        level = null;
        lastLight = UNAVAILABLE;
        samples.clear();
    }

    public static int sample(ClientLevel level, double x, double y, double z) {
        ParticleLightCache cache = LOCAL.get();
        if (cache.level == null || cache.level != level) return UNAVAILABLE;

        int blockX = Mth.floor(x), blockY = Mth.floor(y), blockZ = Mth.floor(z);
        long key = BlockPos.asLong(blockX, blockY, blockZ);
        // A packed position cannot represent coordinates beyond these bounds.
        if (BlockPos.getX(key) != blockX || BlockPos.getY(key) != blockY || BlockPos.getZ(key) != blockZ) return UNAVAILABLE;
        if (key == cache.lastPosition && cache.lastLight != UNAVAILABLE) return cache.lastLight;
        int light = cache.samples.get(key);
        if (light == UNAVAILABLE) {
            BlockPos pos = cache.position.set(blockX, blockY, blockZ);
            light = level.hasChunkAt(pos) ? LightCoordsUtil.getLightCoords(level, pos) : LightCoordsUtil.pack(0, 15);
            if (cache.samples.size() < MAX_SAMPLES) cache.samples.put(key, light);
        }
        cache.lastPosition = key;
        cache.lastLight = light;
        return light;
    }
}
