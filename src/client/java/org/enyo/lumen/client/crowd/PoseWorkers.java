package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import org.enyo.lumen.mixin.client.CrowdModelPartAccess;
import org.enyo.lumen.mixin.client.CrowdPlayerModelAccess;

/**
 * Computes pose records on several threads. setupAnim mutates its model's parts, so each worker
 * poses its own copy of every model (same cubes, same initial poses, current flags); the render
 * thread takes a share too and uses the originals. Nothing here touches ModelPart.render, so
 * Sodium's shared render scratch buffers are never involved. Java float maths is deterministic,
 * so each record is bit-identical to the one the render thread would compute.
 */
final class PoseWorkers {
    /** A job list this short is posed on the render thread alone. */
    private static final int MIN_PARALLEL = 256;
    static final int THREADS = Math.max(0, Math.min(6, Runtime.getRuntime().availableProcessors() / 2 - 1));
    private static final ExecutorService POOL = THREADS == 0 ? null : Executors.newFixedThreadPool(THREADS, r -> {
        Thread t = new Thread(r, "Lumen crowd poser");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY + 1);
        return t;
    });

    /** A worker's copy of a model, the pose slot of each copied part, and the original/copy part pairs. */
    record Copy(PlayerModel model, ModelPart root, Map<ModelPart, Integer> slots, ModelPart[] originals, ModelPart[] copies) {
        /** Flags setupAnim doesn't set keep whatever the original has, as on the render thread. */
        void syncFlags() {
            for (int i = 0; i < copies.length; i++) {
                copies[i].visible = originals[i].visible;
                copies[i].skipDraw = originals[i].skipDraw;
            }
        }
    }

    private static final ThreadLocal<Map<PlayerModel, Copy>> COPIES = ThreadLocal.withInitial(WeakHashMap::new);
    private static final ThreadLocal<PoseStack> STACKS = ThreadLocal.withInitial(PoseStack::new);

    interface Job {
        /** Poses job i; off the render thread it must use {@link #copyOf} models. */
        void run(int i, PoseStack stack, boolean onRenderThread);
    }

    static boolean parallel(int count) {
        return POOL != null && CrowdOptions.PARALLEL_POSES && count >= MIN_PARALLEL;
    }

    /** Runs job 0..count-1, split into contiguous ranges; returns when all are done. */
    static void run(int count, Job job) {
        if (!parallel(count)) {
            PoseStack stack = STACKS.get();
            for (int i = 0; i < count; i++) job.run(i, stack, true);
            return;
        }
        int parts = THREADS + 1;
        CountDownLatch done = new CountDownLatch(THREADS);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int w = 1; w < parts; w++) {
            int from = (int) ((long) count * w / parts), to = (int) ((long) count * (w + 1) / parts);
            POOL.execute(() -> {
                try {
                    PoseStack stack = STACKS.get();
                    for (int i = from; i < to; i++) job.run(i, stack, false);
                } catch (Throwable t) {
                    failure.compareAndSet(null, t);
                } finally {
                    done.countDown();
                }
            });
        }
        PoseStack stack = STACKS.get();
        int mine = (int) ((long) count / parts);
        for (int i = 0; i < mine; i++) job.run(i, stack, true);
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        if (failure.get() != null) throw new IllegalStateException("Crowd pose worker failed", failure.get());
    }

    /** This worker thread's copy of a model, built on first use. */
    static Copy copyOf(PlayerModel model, PlayerMesh mesh) {
        return COPIES.get().computeIfAbsent(model, m -> {
            Map<ModelPart, ModelPart> map = new IdentityHashMap<>();
            ModelPart root = copy(m.root(), map);
            PlayerModel copy = new PlayerModel(root, ((CrowdPlayerModelAccess) (Object) m).lumenCrowd$slim());
            Map<ModelPart, Integer> slots = new IdentityHashMap<>();
            ModelPart[] originals = map.keySet().toArray(ModelPart[]::new);
            ModelPart[] copies = new ModelPart[originals.length];
            for (int i = 0; i < originals.length; i++) {
                copies[i] = map.get(originals[i]);
                slots.put(copies[i], mesh.slotOf(originals[i]));
            }
            return new Copy(copy, root, slots, originals, copies);
        });
    }

    private static ModelPart copy(ModelPart part, Map<ModelPart, ModelPart> map) {
        CrowdModelPartAccess access = (CrowdModelPartAccess) (Object) part;
        Map<String, ModelPart> children = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, ModelPart> e : access.lumenCrowd$children().entrySet()) children.put(e.getKey(), copy(e.getValue(), map));
        ModelPart copy = new ModelPart(access.lumenCrowd$cubes(), children);
        copy.setInitialPose(part.getInitialPose());
        copy.x = part.x; copy.y = part.y; copy.z = part.z;
        copy.xRot = part.xRot; copy.yRot = part.yRot; copy.zRot = part.zRot;
        copy.xScale = part.xScale; copy.yScale = part.yScale; copy.zScale = part.zScale;
        copy.visible = part.visible;
        copy.skipDraw = part.skipDraw;
        map.put(part, copy);
        return copy;
    }

    @SuppressWarnings("unchecked")
    static void setupAnim(Model<?> model, Object state) {
        ((Model<Object>) model).setupAnim(state);
    }

    private PoseWorkers() {}
}
