package org.enyo.lumen.client.dev;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.ScissorState;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import java.lang.reflect.Field;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import net.caffeinemc.mods.sodium.api.vertex.format.common.ParticleVertex;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.particle.SingleQuadParticle.Layer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.render.FeatureBatching;
import org.enyo.lumen.client.render.ParticleLightCache;
import org.enyo.lumen.client.render.ParticleOptions;
import org.enyo.lumen.client.render.RenderTypeStageAccess;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.joml.Matrix3x2f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class ImmediateRenderingSmokeTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.runOnClient(client -> {
            if (!VulkanPackRenderer.isVulkan()) throw new AssertionError("Expected a Vulkan client");
            verifyFeatureBatches();
            verifyParticleGeometry();
            benchmarkParticleQuads();
        });
        try (var world = context.worldBuilder().create()) {
            world.getConnection().waitForChunksRender();
            context.runOnClient(ImmediateRenderingSmokeTest::verifyParticleExtraction);
            context.setScreen(AnimatedItemsScreen::new);
            context.waitTicks(8);
            context.runOnClient(client -> {
                Object gui = field(client.gameRenderer, "guiRenderer");
                Object atlas = field(gui, "lumen$animatedAtlas");
                if ((atlas != null) != FeatureBatching.ENABLED) throw new AssertionError("Unexpected animated item atlas state");
            });
            context.takeScreenshot(FeatureBatching.ENABLED ? "immediate-animated-items" : "immediate-animated-items-baseline");
        }
        LumenClient.LOGGER.info("LUMEN_IMMEDIATE_RENDERING: PASS");
    }

    private static void verifyFeatureBatches() {
        var setup = RenderSetup.builder(RenderPipelines.DEBUG_QUADS).createRenderSetup();
        var first = RenderType.create("lumen_smoke_first", setup);
        var second = RenderType.create("lumen_smoke_second", setup);
        var otherMaterial = RenderType.create("lumen_smoke_material", setup);
        ((RenderTypeStageAccess) otherMaterial).lumen$materialId(2);
        var sorted = RenderSetup.builder(RenderPipelines.DEBUG_QUADS).sortOnUpload().createRenderSetup();
        var sortedFirst = RenderType.create("lumen_smoke_sorted_first", sorted);
        var sortedSecond = RenderType.create("lumen_smoke_sorted_second", sorted);
        int expected = FeatureBatching.ENABLED ? 1 : 2;
        if (drawCount(new RenderType[]{first, second}, false) != expected
                || drawCount(new RenderType[]{first, second}, true) != 2
                || drawCount(new RenderType[]{first, otherMaterial, second}, false) != 3
                || drawCount(new RenderType[]{sortedFirst, sortedSecond}, false) != 2) {
            throw new AssertionError("Equivalent draws must batch without crossing scissors, materials or sorted draw boundaries");
        }
    }

    private static void verifyParticleExtraction(Minecraft client) {
        var camera = client.gameRenderer.mainCamera();
        var origin = camera.position();
        var frustum = new Frustum(new Matrix4f(), new Matrix4f()) {
            @Override public boolean pointInFrustum(double x, double y, double z) { return true; }
        };
        var group = new QuadParticleGroup(client.particleEngine, ParticleRenderType.SINGLE_QUADS);
        int[] extracted = {0};
        for (int offset : new int[]{8, 64}) {
            group.add(new SingleQuadParticle(client.level, origin.x + offset, origin.y, origin.z, null) {
                @Override protected Layer getLayer() { return Layer.OPAQUE; }
                @Override public void extract(QuadParticleRenderState state, Camera camera, float tick) { extracted[0]++; }
            });
        }
        int previousDistance = ParticleOptions.distance();
        try {
            ParticleOptions.setDistance(32);
            group.extractRenderState(frustum, camera, 0);
            if (extracted[0] != (ParticleOptions.OPTIMIZE ? 1 : 2)) throw new AssertionError("Particle distance limit failed");
            ParticleOptions.setDistance(0);
            extracted[0] = 0;
            group.extractRenderState(frustum, camera, 0);
            if (extracted[0] != 2) throw new AssertionError("Unlimited particle distance skipped a particle");
        } finally {
            ParticleOptions.setDistance(previousDistance);
        }

        var pos = net.minecraft.core.BlockPos.containing(origin);
        int reference = net.minecraft.util.LightCoordsUtil.getLightCoords(client.level, pos);
        var cache = ParticleLightCache.begin(client.level);
        try {
            int first = ParticleLightCache.sample(client.level, origin.x, origin.y, origin.z);
            int repeat = ParticleLightCache.sample(client.level, origin.x, origin.y, origin.z);
            if (first != reference || repeat != reference) throw new AssertionError("Cached particle light changed the vanilla value");
        } finally {
            cache.end();
        }
        if (ParticleLightCache.sample(client.level, origin.x, origin.y, origin.z) != ParticleLightCache.UNAVAILABLE) {
            throw new AssertionError("Particle light cache survived the extraction");
        }
    }

    private static int drawCount(RenderType[] types, boolean changeScissor) {
        var oldScissor = new ScissorState(RenderSystem.getScissorStateForRenderTypeDraws());
        try (var buffer = new StagedVertexBuffer(() -> "Lumen immediate rendering fixture", 4096)) {
            var frame = new FeatureFrameContext(null, null, null, null, null, null, null, buffer);
            var feature = new RenderTypeFeatureRenderer<SubmitNode>() {
                @Override protected void buildGroup(FeatureFrameContext context, List<SubmitNode> submits) {
                    for (int i = 0; i < types.length; i++) {
                        if (changeScissor) RenderSystem.enableScissorForRenderTypeDraws(i, 0, 16, 16);
                        var vertices = getVertexBuilder(types[i]);
                        for (int j = 0; j < 4; j++) vertices.addVertex(j & 1, j >> 1, 0).setColor(-1);
                    }
                }
            };
            feature.prepareGroup(frame, List.of(), true);
            return ((List<?>) field(buffer, "draws")).size();
        } finally {
            RenderSystem.getScissorStateForRenderTypeDraws().setFrom(oldScissor);
        }
    }

    private static void verifyParticleGeometry() {
        var rotation = new Quaternionf().rotationXYZ(0.4f, -0.17f, 1.2f);
        var state = new QuadParticleRenderState();
        int quads = 65;
        for (int i = 0; i < quads; i++) {
            state.add(Layer.TRANSLUCENT, i + 1, 2, 3, rotation.x, rotation.y, rotation.z, rotation.w,
                    0.25f, 0.1f, 0.8f, 0.2f, 0.9f, 0xAABBCCDD, 0xE00040);
        }
        int[] cornerX = {1, 1, -1, -1};
        int[] cornerY = {-1, 1, 1, -1};
        try (var arena = new ByteBufferBuilder(quads * 4 * ParticleVertex.STRIDE)) {
            var buffer = new BufferBuilder(arena, PrimitiveTopology.QUADS, ParticleVertex.FORMAT);
            state.buildLayer(Layer.TRANSLUCENT, buffer);
            try (var mesh = buffer.buildOrThrow()) {
                if (mesh.drawState().vertexCount() != quads * 4) throw new AssertionError("Incorrect quad vertex count");
                var data = mesh.vertexBuffer().order(ByteOrder.nativeOrder());
                for (int i = 0; i < quads * 4; i++) {
                    int corner = i % 4;
                    int offset = i * ParticleVertex.STRIDE;
                    var point = new Vector3f(cornerX[corner], cornerY[corner], 0).rotate(rotation).mul(0.25f).add(i / 4 + 1, 2, 3);
                    if (Math.abs(point.x - data.getFloat(offset)) > 1e-6 || Math.abs(point.y - data.getFloat(offset + 4)) > 1e-6
                            || Math.abs(point.z - data.getFloat(offset + 8)) > 1e-6) {
                        throw new AssertionError("Particle quad position or vertex order changed");
                    }
                    if (data.getFloat(offset + 12) != (cornerX[corner] > 0 ? 0.8f : 0.1f)
                            || data.getFloat(offset + 16) != (cornerY[corner] > 0 ? 0.2f : 0.9f)) {
                        throw new AssertionError("Particle quad UVs changed");
                    }
                    if (data.get(offset + 20) != (byte) 0xBB || data.get(offset + 21) != (byte) 0xCC
                            || data.get(offset + 22) != (byte) 0xDD || data.get(offset + 23) != (byte) 0xAA) {
                        throw new AssertionError("Particle color changed");
                    }
                    if (data.getShort(offset + 24) != 0x40 || data.getShort(offset + 26) != 0xE0) {
                        throw new AssertionError("Particle light changed");
                    }
                }
            }
        }
    }

    private static void benchmarkParticleQuads() {
        int particles = 2048;
        var state = new QuadParticleRenderState();
        var rotation = new Quaternionf();
        for (int i = 0; i < particles; i++) {
            rotation.rotationXYZ(i * 0.03f, i * 0.01f, i * 0.07f);
            state.add(Layer.TRANSLUCENT, i / 64f, i % 64, 2, rotation.x, rotation.y, rotation.z, rotation.w,
                    0.35f, 0, 1, 0, 1, -1, 0xF000F0);
        }
        long[] times = new long[21];
        float checksum = 0;
        try (var arena = new ByteBufferBuilder(particles * 4 * ParticleVertex.STRIDE)) {
            for (int i = 0; i < 512; i++) checksum += buildLayer(state, arena, particles);
            for (int sample = 0; sample < times.length; sample++) {
                long start = System.nanoTime();
                for (int i = 0; i < 64; i++) checksum += buildLayer(state, arena, particles);
                times[sample] = (System.nanoTime() - start) / 64;
            }
        }
        if (!Float.isFinite(checksum)) throw new AssertionError("Particle benchmark produced invalid geometry");
        Arrays.sort(times);
        LumenClient.LOGGER.info("Immediate quad build optimized={}, particles={}, medianUs={}, p95Us={}, checksum={}",
                ParticleOptions.OPTIMIZE, particles, times[10] / 1000.0, times[19] / 1000.0, checksum);
    }

    private static float buildLayer(QuadParticleRenderState state, ByteBufferBuilder arena, int particles) {
        var buffer = new BufferBuilder(arena, PrimitiveTopology.QUADS, ParticleVertex.FORMAT);
        state.buildLayer(Layer.TRANSLUCENT, buffer);
        try (var mesh = buffer.buildOrThrow()) {
            if (mesh.drawState().vertexCount() != particles * 4) throw new AssertionError("Incorrect benchmark vertex count");
            return mesh.vertexBuffer().getFloat((particles * 4 - 1) * ParticleVertex.STRIDE);
        }
    }

    private static Object field(Object object, String name) {
        try {
            Field field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static final class AnimatedItemsScreen extends Screen {
        private AnimatedItemsScreen() { super(Component.literal("Animated item fixture")); }

        @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            graphics.fill(0, 0, width, height, 0xFF303030);
            var items = List.of(Items.DIAMOND, Items.EMERALD, Items.DIAMOND_SWORD, Items.TORCH,
                    Items.CRAFTING_TABLE, Items.GOLD_INGOT, Items.GOLDEN_APPLE, Items.ENDER_PEARL);
            for (int i = 0; i < items.size(); i++) {
                var state = new TrackingItemStackRenderState();
                minecraft.getItemModelResolver().updateForTopItem(state, new ItemStack(items.get(i)), ItemDisplayContext.GUI, minecraft.level, null, 0);
                state.setAnimated();
                graphics.guiRenderState.addItem(new GuiItemRenderState(new Matrix3x2f(), state, 12 + i * 18, 16, null));
            }
        }
    }

}
