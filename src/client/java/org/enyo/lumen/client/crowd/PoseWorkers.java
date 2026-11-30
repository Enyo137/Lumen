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

final class PoseWorkers {

    private static final int MIN_PARALLEL = 256;
    static final int THREADS = Math.max(0, Math.min(6, Runtime.getRuntime().availableProcessors() / 2 - 1));
    private static final ExecutorService POOL = THREADS == 0 ? null : Executors.newFixedThreadPool(THREADS, r -> {
        Thread t = new Thread(r, "Lumen crowd poser");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY + 1);
        return t;
    });

    record Copy(Model<?> model, ModelPart root, Map<ModelPart, Integer> slots, ModelPart[] originals, ModelPart[] copies) {

        void syncFlags() {
            for (int i = 0; i < copies.length; i++) {
                copies[i].visible = originals[i].visible;
                copies[i].skipDraw = originals[i].skipDraw;
            }
        }
    }

    private static final ThreadLocal<Map<Model<?>, Copy>> COPIES = ThreadLocal.withInitial(WeakHashMap::new);
    private static final ThreadLocal<PoseStack> STACKS = ThreadLocal.withInitial(PoseStack::new);

    interface Job {

        void run(int i, PoseStack stack, boolean onRenderThread);
    }

    static boolean parallel(int count) {
        return POOL != null && CrowdOptions.PARALLEL_POSES && count >= MIN_PARALLEL;
    }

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

    static int parts() { return POOL == null || !CrowdOptions.PARALLEL_POSES ? 1 : THREADS + 1; }

    static void split(java.util.function.IntConsumer job) {
        int parts = parts();
        if (parts == 1) { job.accept(0); return; }
        CountDownLatch done = new CountDownLatch(parts - 1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int p = 1; p < parts; p++) {
            int part = p;
            POOL.execute(() -> {
                try { job.accept(part); }
                catch (Throwable t) { failure.compareAndSet(null, t); }
                finally { done.countDown(); }
            });
        }
        job.accept(0);
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        if (failure.get() != null) throw new IllegalStateException("Crowd worker failed", failure.get());
    }

    private static final int MIN_SPLIT = 64;

    interface Range { void run(int from, int to); }

    static void splitRange(int count, Range job) {
        int parts = count < MIN_SPLIT ? 1 : Math.min(parts(), Math.max(1, count / (MIN_SPLIT / 2)));
        if (parts == 1) { job.run(0, count); return; }
        int p = parts;
        split(part -> { if (part < p) job.run((int) ((long) count * part / p), (int) ((long) count * (part + 1) / p)); });
    }

    static Copy copyOf(Model<?> model, PlayerMesh mesh) {
        return COPIES.get().computeIfAbsent(model, m -> {
            Map<ModelPart, ModelPart> map = new IdentityHashMap<>();
            ModelPart root = copy(m.root(), map);
            Model<?> copy = m instanceof net.minecraft.client.model.player.PlayerCapeModel
                    ? new net.minecraft.client.model.player.PlayerCapeModel(root)
                    : m instanceof net.minecraft.client.model.object.equipment.ShieldModel
                    ? new net.minecraft.client.model.object.equipment.ShieldModel(root)
                    : new PlayerModel(root, ((CrowdPlayerModelAccess) (Object) m).lumenCrowd$slim());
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
