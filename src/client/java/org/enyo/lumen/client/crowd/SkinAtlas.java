package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * 64x64 player skins copied GPU-to-GPU into one 4096x4096 texture (4096 slots), so players with
 * different skins can share a draw. Texels are copied unchanged and sampled with the skin's own
 * sampler, so each player still sees its own skin's texels.
 */
public final class SkinAtlas {
    static final int SIZE = 4096;
    static final int SKIN = 64;
    static final int PER_ROW = SIZE / SKIN;
    static final int SLOTS = PER_ROW * PER_ROW;

    private static @Nullable GpuTexture texture;
    private static @Nullable GpuTextureView view;
    private static final Map<GpuTexture, Integer> SLOT_OF = new IdentityHashMap<>();
    private static final BitSet USED = new BitSet(SLOTS);
    private static int sweep;

    /** Render thread, outside render passes. Returns the slot holding {@code skin}, or -1. */
    static int slot(GpuTexture skin) {
        Integer known = SLOT_OF.get(skin);
        if (known != null) return known;
        if (skin.getWidth(0) != SKIN || skin.getHeight(0) != SKIN || skin.getFormat() != GpuFormat.RGBA8_UNORM
                || (skin.usage() & GpuTexture.USAGE_COPY_SRC) == 0 || skin.isClosed()) {
            return -1;
        }
        int free = USED.nextClearBit(0);
        if (free >= SLOTS) {
            reclaimClosed();
            free = USED.nextClearBit(0);
            if (free >= SLOTS) return -1;
        }
        ensureTexture();
        // Not copyTextureToTexture: on the 26.3 GL backend its blit treats width/height as the end
        // corner, so copies to a non-zero destination are stretched. A GPU staging buffer avoids it.
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToBuffer(skin, staging(), 0L, () -> {}, 0);
        encoder.copyBufferToTexture(staging.slice(0L, (long) SKIN * SKIN * 4), 0, 0, SKIN, SKIN, texture,
                (free % PER_ROW) * SKIN, (free / PER_ROW) * SKIN, SKIN, SKIN, 0, 0);
        USED.set(free);
        SLOT_OF.put(skin, free);
        if (++sweep % 256 == 0) reclaimClosed();
        return free;
    }

    /** Skins whose texture was released (player gone, skin reloaded) give their slot back. */
    private static void reclaimClosed() {
        for (Iterator<Map.Entry<GpuTexture, Integer>> it = SLOT_OF.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<GpuTexture, Integer> e = it.next();
            if (e.getKey().isClosed()) {
                USED.clear(e.getValue());
                it.remove();
            }
        }
    }

    private static com.mojang.renderpearl.api.buffers.@Nullable GpuBuffer staging;

    private static com.mojang.renderpearl.api.buffers.GpuBuffer staging() {
        if (staging == null) {
            staging = RenderSystem.getDevice().createBuffer(() -> "Lumen crowd skin staging",
                    com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST | com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_SRC, (long) SKIN * SKIN * 4);
        }
        return staging;
    }

    static float u(int slot) { return (slot % PER_ROW) * (float) SKIN / SIZE; }
    static float v(int slot) { return (slot / PER_ROW) * (float) SKIN / SIZE; }
    static float scale() { return (float) SKIN / SIZE; }

    static GpuTextureView view() {
        ensureTexture();
        return view;
    }

    private static void ensureTexture() {
        if (texture != null) return;
        var device = RenderSystem.getDevice();
        texture = device.createTexture("Lumen crowd skin atlas", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
        view = device.createTextureView(texture);
    }

    /** Debug: asynchronously writes the atlas to a PNG (render thread, outside passes). */
    public static void dump(java.nio.file.Path file) {
        if (texture == null) return;
        var device = RenderSystem.getDevice();
        var buffer = device.createBuffer(() -> "atlas dump", com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ | com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST, (long) SIZE * SIZE * 4);
        device.createCommandEncoder().copyTextureToBuffer(texture, buffer, 0L, () -> {
            try (var view = buffer.slice().map(true, false); var image = new com.mojang.blaze3d.platform.NativeImage(SIZE, SIZE, false)) {
                org.lwjgl.system.MemoryUtil.memCopy(org.lwjgl.system.MemoryUtil.memAddress(view.data()), image.getPointer(), (long) SIZE * SIZE * 4);
                image.writeToFile(file);
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger("lumen").error("atlas dump failed", e);
            } finally {
                buffer.close();
            }
        }, 0);
    }

    private SkinAtlas() {}
}
