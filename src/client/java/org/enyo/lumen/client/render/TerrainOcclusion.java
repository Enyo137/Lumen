package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuFence;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.LumenClient;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;
import org.enyo.lumen.mixin.client.VulkanCommandsAccessor;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;
import static org.lwjgl.vulkan.VK12.*;

/** Counts hidden Sodium solid batches using delayed Vulkan queries for an identical view. */
public final class TerrainOcclusion {
    private static final int LIMIT = 16;
    private static final int UNIFORM_BYTES = 64 + LIMIT * 32;
    // Sodium's compact vertices cover [-8, 24] relative to each 16-block section.
    private static final float MARGIN = 9;
    private static final boolean SODIUM = FabricLoader.getInstance().isModLoaded("sodium");
    public static final boolean SKIP_DRAWS = Boolean.getBoolean("lumen.terrain.occlusionSkip");
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("lumen", "terrain_occlusion");
    private static final TerrainVisibility VISIBILITY = new TerrainVisibility();
    private static final Matrix4f MATRIX = new Matrix4f();
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static final Matrix4f MODEL_VIEW = new Matrix4f();
    private static final Slot[] SLOTS = new Slot[3];
    private static VulkanDevice device;
    private static RenderPipeline pipeline;
    private static long pipelineGeneration = -1;
    private static Slot recording;
    private static GpuTexture depth;
    private static GpuTexture color;
    private static boolean active, solidSeen, matchingView, failed;
    private static long revision, scannedEpoch;
    public static long queries, results, hiddenResults, expiredResults, wouldSkip, rejected, candidateDrawCommands;

    private static final class Slot {
        final TerrainOcclusionRegion[] regions = new TerrainOcclusionRegion[LIMIT];
        final float[] bounds = new float[LIMIT * 8];
        long pool, epoch;
        GpuBuffer uniform;
        GpuFence fence;
        int count;
        boolean issued;
    }

    private TerrainOcclusion() {}

    public static boolean enabled() {
        var manager = LumenShaderManager.INSTANCE;
        return SODIUM && TerrainOptions.OCCLUSION && !failed && ShadowRenderer.drawing == null
                && (manager == null || manager.activeRenderer() == null)
                && VulkanPackRenderer.isVulkan();
    }

    public static void beginFrame() {
        active = false;
        matchingView = false;
        solidSeen = false;
        if (!TerrainOptions.OCCLUSION || !enabled()) {
            VISIBILITY.invalidate();
            return;
        }
        var client = Minecraft.getInstance();
        var target = client.gameRenderer.mainRenderTarget();
        if (client.level == null || target.getColorTexture() == null || target.getDepthTexture() == null
                || target.getColorTexture().getFormat() != GpuFormat.RGBA8_UNORM
                || target.getDepthTexture().getFormat() != GpuFormat.D32_FLOAT) {
            VISIBILITY.invalidate();
            return;
        }
        if (color != target.getColorTexture() || depth != target.getDepthTexture()) {
            color = target.getColorTexture();
            depth = target.getDepthTexture();
            VISIBILITY.invalidate();
        }
        active = true;
    }

    /** Called before Sodium builds the solid batches for the main target. */
    public static void beginSolid(RenderTarget target, Matrix4fc projection, Matrix4fc modelView,
            double x, double y, double z) {
        matchingView = false;
        if (!active || !enabled() || target.getDepthTexture() != depth || target.getColorTexture() != color) return;
        if (solidSeen) {
            VISIBILITY.invalidate();
            return;
        }
        solidSeen = true;
        if (!PROJECTION.equals(projection) || !MODEL_VIEW.equals(modelView)) {
            PROJECTION.set(projection);
            MODEL_VIEW.set(modelView);
            VISIBILITY.invalidate();
        }
        MATRIX.set(projection).mul(modelView);
        revision = ShadowBatchEpoch.revision();
        VISIBILITY.update(Minecraft.getInstance().level, MATRIX, x, y, z, revision, target.width, target.height);
        matchingView = true;
        try {
            poll();
            // This hook runs before Sodium opens its pass, where Vulkan permits the reset.
            if (VISIBILITY.stable() && scannedEpoch != VISIBILITY.epoch()) prepareQueries();
        } catch (RuntimeException failure) {
            fail(failure);
        }
    }

    public static boolean currentSolid() {
        return matchingView && active && ShadowRenderer.drawing == null && revision == ShadowBatchEpoch.revision();
    }

    public static boolean collecting() {
        return recording != null && recording.count < LIMIT && currentSolid();
    }

    public static void consider(TerrainOcclusionRegion region, float x, float y, float z,
            float width, float height, float length) {
        if (region.lumen$testedEpoch() == VISIBILITY.epoch()) return;
        x -= MARGIN;
        y -= MARGIN;
        z -= MARGIN;
        width += 2 * MARGIN;
        height += 2 * MARGIN;
        length += 2 * MARGIN;
        if (!TerrainVisibility.beyondNearPlane(MATRIX, x, y, z, width, height, length)) return;
        int index = recording.count++;
        recording.regions[index] = region;
        int offset = index * 8;
        recording.bounds[offset] = x;
        recording.bounds[offset + 1] = y;
        recording.bounds[offset + 2] = z;
        recording.bounds[offset + 4] = width;
        recording.bounds[offset + 5] = height;
        recording.bounds[offset + 6] = length;
    }

    public static boolean skip(TerrainOcclusionRegion region, int commands) {
        if (!currentSolid() || !TerrainVisibility.hidden(region.lumen$testedEpoch(), VISIBILITY.epoch(),
                region.lumen$hidden())) return false;
        wouldSkip++;
        candidateDrawCommands += commands;
        if (SKIP_DRAWS) rejected++;
        return SKIP_DRAWS;
    }

    /** Appends the boxes to Sodium's existing solid pass after its last draw. */
    public static void drawQueries(RenderPass pass) {
        var slot = recording;
        if (!currentSolid() || slot == null || !VISIBILITY.stable()) return;
        if (slot.count < LIMIT) scannedEpoch = VISIBILITY.epoch();
        if (slot.count == 0) return;
        try {
            try (var mapped = slot.uniform.map(false, true)) {
                var data = mapped.data().order(ByteOrder.nativeOrder());
                MATRIX.get(0, data);
                data.position(64).asFloatBuffer().put(slot.bounds, 0, slot.count * 8);
            }
            pass.setPipeline(pipeline);
            pass.setUniform("TerrainQueryBounds", slot.uniform);
            var commands = commands();
            slot.epoch = VISIBILITY.epoch();
            for (int i = 0; i < slot.count; i++) {
                vkCmdBeginQuery(commands, slot.pool, i, 0);
                slot.issued = true;
                try {
                    pass.draw(36, 1, 0, i);
                } finally {
                    vkCmdEndQuery(commands, slot.pool, i);
                }
                slot.regions[i].lumen$visibility(slot.epoch, false);
                queries++;
            }
        } catch (RuntimeException failure) {
            fail(failure);
        }
    }

    public static void endFrame() {
        if (recording != null) {
            if (recording.issued) {
                recording.fence = RenderSystem.getDevice().createCommandEncoder().createFence();
            } else {
                clear(recording);
            }
        }
        if (!solidSeen) VISIBILITY.invalidate();
        recording = null;
        active = false;
        matchingView = false;
    }

    private static void poll() {
        if (device == null) return;
        for (var slot : SLOTS) {
            if (slot == null || slot.fence == null || !slot.fence.awaitCompletion(0)) continue;
            try (var stack = MemoryStack.stackPush()) {
                var data = stack.mallocLong(slot.count);
                int status = vkGetQueryPoolResults(device.vkDevice(), slot.pool, 0, slot.count,
                        data, Long.BYTES, VK_QUERY_RESULT_64_BIT);
                if (status != VK_SUCCESS) throw new IllegalStateException("Terrain query readback: " + status);
                for (int i = 0; i < slot.count; i++) {
                    results++;
                    if (!currentSolid() || slot.epoch != VISIBILITY.epoch() || slot.regions[i] == null) {
                        expiredResults++;
                        continue;
                    }
                    boolean hidden = data.get(i) == 0;
                    if (hidden) hiddenResults++;
                    slot.regions[i].lumen$visibility(slot.epoch, hidden);
                }
            }
            slot.fence.close();
            slot.fence = null;
            clear(slot);
        }
    }

    private static void prepareQueries() {
        prepareResources();
        for (var slot : SLOTS) {
            if (slot.fence == null) {
                recording = slot;
                vkCmdResetQueryPool(commands(), slot.pool, 0, LIMIT);
                return;
            }
        }
    }

    private static void prepareResources() {
        var frontend = RenderSystem.getDevice();
        if (device == null) device = (VulkanDevice) ((GpuDeviceAccessor) frontend).lumen$getBackend();
        var cache = (NativePipelineCache) device;
        if (pipeline == null) {
            pipeline = RenderPipeline.builder().withLocation(SHADER).withVertexShader(SHADER).withFragmentShader(SHADER)
                    .withCull(false).withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .withBindGroupLayout(BindGroupLayout.builder().withUniform("TerrainQueryBounds", UniformType.UNIFORM_BUFFER).build())
                    .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                    .withColorTargetState(0, new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_NONE))
                    .build();
        }
        if (pipelineGeneration != cache.lumen$generation()) {
            if (!frontend.precompilePipeline(pipeline, (id, type) -> type == ShaderType.VERTEX ? VERTEX : FRAGMENT).isValid()) {
                throw new IllegalStateException("Terrain query pipeline failed to compile");
            }
            pipelineGeneration = cache.lumen$generation();
        }
        if (SLOTS[0] != null) return;
        try (var stack = MemoryStack.stackPush()) {
            var info = VkQueryPoolCreateInfo.calloc(stack).sType$Default().queryType(VK_QUERY_TYPE_OCCLUSION).queryCount(LIMIT);
            var handle = stack.mallocLong(1);
            for (int i = 0; i < SLOTS.length; i++) {
                var slot = SLOTS[i] = new Slot();
                int status = vkCreateQueryPool(device.vkDevice(), info, null, handle);
                if (status != VK_SUCCESS) throw new IllegalStateException("Terrain query pool: " + status);
                slot.pool = handle.get(0);
                slot.uniform = frontend.createBuffer(() -> "Terrain query bounds",
                        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, UNIFORM_BYTES);
            }
        }
    }

    private static org.lwjgl.vulkan.VkCommandBuffer commands() {
        return ((VulkanCommandsAccessor) device.createCommandEncoder()).lumen$commands();
    }

    private static void fail(RuntimeException failure) {
        active = false;
        failed = true;
        VISIBILITY.invalidate();
        LumenClient.LOGGER.warn("Lumen disabled experimental terrain occlusion", failure);
    }

    private static void clear(Slot slot) {
        Arrays.fill(slot.regions, null);
        slot.count = 0;
        slot.issued = false;
    }

    public static void retirePipeline() {
        if (pipeline != null) {
            ((NativePipelineCache) device).lumen$retire(pipeline, List.of(SHADER));
            pipeline = null;
        }
        // The backend queues these buffers before it drains its device work.
        for (var slot : SLOTS) if (slot != null && slot.uniform != null) slot.uniform.close();
    }

    public static void unload() {
        active = false;
        matchingView = false;
        VISIBILITY.clear();
        for (var slot : SLOTS) if (slot != null) Arrays.fill(slot.regions, null);
    }

    /** Called after the backend has drained device work. */
    public static void close() {
        unload();
        for (var slot : SLOTS) {
            if (slot == null) continue;
            if (slot.fence != null) slot.fence.close();
            if (slot.pool != 0) vkDestroyQueryPool(device.vkDevice(), slot.pool, null);
        }
        Arrays.fill(SLOTS, null);
        recording = null;
        device = null;
        depth = null;
        color = null;
        pipelineGeneration = -1;
        failed = false;
    }

    private static final String VERTEX = """
            #version 450
            layout(std140) uniform TerrainQueryBounds {
                mat4 transform;
                vec4 bounds[32];
            };
            const int corners[36] = int[36](0,2,1,1,2,3,4,5,6,5,7,6,0,1,4,1,5,4,2,6,3,3,6,7,0,4,2,2,4,6,1,3,5,3,7,5);
            void main() {
                int box = gl_InstanceIndex * 2;
                int corner = corners[gl_VertexIndex];
                vec3 p = vec3(corner & 1, (corner >> 1) & 1, (corner >> 2) & 1);
                gl_Position = transform * vec4(bounds[box].xyz + p * bounds[box + 1].xyz, 1.0);
            }
            """;
    private static final String FRAGMENT = "#version 450\nvoid main() {}\n";
}
