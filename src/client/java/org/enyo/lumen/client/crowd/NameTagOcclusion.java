package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;

/**
 * Player bodies hide the faint see-through copy of name tags behind them. Vanilla draws that copy
 * last with no depth test, so a tag shows through any player in front of it. Here, just before the
 * see-through pass, the instanced players' depth is drawn into a private depth target; the
 * see-through text pipelines are swapped for variants that drop a tag pixel only where a player is
 * nearer than the tag and is what the camera actually sees there (its depth equals the scene's).
 * Tags still show through walls, water and other blocks exactly as in vanilla, and tags in front
 * of a player still draw over it. Only instanced players occlude (no shader pack, instancing on).
 */
public final class NameTagOcclusion {
    private static final Identifier FRAGMENT = Identifier.fromNamespaceAndPath("lumen", "core/text_player_occluded");
    private static final Map<RenderPipeline, Variant> VARIANTS = new HashMap<>();
    private static @Nullable TextureTarget playerDepth;
    private static @Nullable GpuTextureView sceneDepth;
    private static boolean ready;
    /** Frames on which tags were tested against player depth (for the smoke test). */
    public static long framesApplied;

    /** LevelRenderer.executeSeeThrough, before its render pass: draws the instanced players' depth. */
    public static void prepare(FeatureRenderDispatcher.PreparedFrame frame, RenderTarget main) {
        ready = false;
        if (!CrowdOptions.NAME_TAG_OCCLUSION || !InstancedPlayers.enabled()) return;
        InstancedPlayers.Frame instances = ((FrameHolder) frame).lumenCrowd$instances();
        if (instances == null || !InstancedPlayers.hasPlayers(instances)) return;
        GpuTextureView depth = main.getDepthTextureView();
        if (depth == null) return;
        TextureTarget target = playerDepth;
        if (target == null) {
            playerDepth = target = new TextureTarget("Lumen player depth for name tags", main.width, main.height, GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT);
        } else if (target.width != main.width || target.height != main.height) {
            target.resize(main.width, main.height);
        }
        // 26.3 depth is reversed (near = 1, far = 0, test GREATER_THAN_OR_EQUAL): clear to far.
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Lumen player depth for name tags",
                target.getColorTextureView(), Optional.of(new Vector4f(0f)), target.getDepthTextureView(), OptionalDouble.of(0.0))) {
            RenderSystem.bindDefaultUniforms(pass);
            InstancedPlayers.drawAll(instances, pass);
        }
        sceneDepth = depth;
        ready = true;
        framesApplied++;
    }

    /** The see-through pass, with the tag pipelines swapped when player depth is ready. */
    public static RenderPass wrap(RenderPass pass) {
        return ready ? new Occluding(pass) : pass;
    }

    public static void finish() {
        ready = false;
        sceneDepth = null;
    }

    private static @Nullable CompiledRenderPipeline variant(CompiledRenderPipeline compiled) {
        RenderPipeline original;
        if (compiled == RenderSystem.getCompiledPipeline(RenderPipelines.TEXT_SEE_THROUGH)) original = RenderPipelines.TEXT_SEE_THROUGH;
        else if (compiled == RenderSystem.getCompiledPipeline(RenderPipelines.TEXT_GRAYSCALE_SEE_THROUGH)) original = RenderPipelines.TEXT_GRAYSCALE_SEE_THROUGH;
        else return null;
        // A resource pack's own text fragment shader (with the depth test run first) when it replaced
        // vanilla's; null (keep vanilla's see-through text) only if nothing can build the variant.
        Variant variant = VARIANTS.computeIfAbsent(original, NameTagOcclusion::variants);
        return org.enyo.lumen.client.render.PackProofPipelines.get(variant.standard(), variant.adapted());
    }

    private record Variant(RenderPipeline standard, org.enyo.lumen.client.render.PackProofPipelines.@Nullable Adapted adapted) {}

    /** The tag test of text_player_occluded.fsh, run before a pack's own text fragment shader. */
    private static final String DEPTH_UNIFORMS = "uniform sampler2D LumenPlayerDepth;\nuniform sampler2D LumenSceneDepth;\n";
    private static final String DEPTH_TEST = """
                ivec2 lumen_pixel = ivec2(gl_FragCoord.xy);
                float lumen_playerDepth = texelFetch(LumenPlayerDepth, lumen_pixel, 0).r;
                if (lumen_playerDepth > gl_FragCoord.z && lumen_playerDepth >= texelFetch(LumenSceneDepth, lumen_pixel, 0).r - 1e-6) {
                    discard;
                }
            """;

    private static Variant variants(RenderPipeline o) {
        String name = o.getLocation().getPath().replace('/', '_');
        RenderPipeline standard = build(o, Identifier.fromNamespaceAndPath("lumen", "nametag/" + name), FRAGMENT);
        Identifier packFragment = o.getShaders().get(ShaderType.FRAGMENT);
        var adapted = new org.enyo.lumen.client.render.PackProofPipelines.Adapted(
                build(o, Identifier.fromNamespaceAndPath("lumen", "nametag_adapted/" + name), Identifier.fromNamespaceAndPath("lumen", "core/nametag_adapted/" + name)),
                ShaderType.FRAGMENT, packFragment,
                source -> org.enyo.lumen.client.render.PackShaderWrapper.wrapFragment(source, DEPTH_UNIFORMS, DEPTH_TEST));
        return new Variant(standard, adapted);
    }

    /** The vanilla pipeline with the fragment shader swapped and the two depth samplers added. */
    private static RenderPipeline build(RenderPipeline o, Identifier location, Identifier fragment) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(location)
                .withVertexShader(o.getShaders().get(ShaderType.VERTEX))
                .withFragmentShader(fragment)
                .withPolygonMode(o.getPolygonMode())
                .withCull(o.isCull());
        for (String flag : o.getShaderDefines().flags()) builder.withShaderDefine(flag);
        for (Map.Entry<String, String> e : o.getShaderDefines().values().entrySet()) {
            try { builder.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue())); }
            catch (NumberFormatException notInt) {
                try { builder.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue())); }
                catch (NumberFormatException ignored) { }
            }
        }
        for (BindGroupLayout layout : o.getBindGroupLayouts()) builder.withBindGroupLayout(layout);
        builder.withBindGroupLayout(BindGroupLayout.builder()
                .withUniform("LumenPlayerDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("LumenSceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
                .build());
        List<ColorTargetState> targets = o.getColorTargetStates();
        for (int i = 0; i < targets.size(); i++) {
            if (targets.get(i) != null) builder.withColorTargetState(i, targets.get(i));
            else builder.withUnusedColorTargetState(i);
        }
        // See-through text has no depth state (no test, no write); keep it that way.
        builder.withDepthStencilState(Optional.ofNullable(o.getDepthStencilState()));
        List<VertexFormat> bindings = o.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) if (bindings.get(i) != null) builder.withVertexBinding(i, bindings.get(i));
        builder.withPrimitiveTopology(o.getPrimitiveTopology());
        return builder.build();
    }

    /** Delegates everything; swaps the see-through text pipelines and binds the depth textures. */
    private static final class Occluding implements RenderPass {
        private final RenderPass pass;

        Occluding(RenderPass pass) { this.pass = pass; }

        @Override
        public void setPipeline(CompiledRenderPipeline pipeline) {
            CompiledRenderPipeline swapped = variant(pipeline);
            if (swapped == null) { pass.setPipeline(pipeline); return; }
            pass.setPipeline(swapped);
            GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            pass.setUniform("LumenPlayerDepth", playerDepth.getDepthTextureView(), nearest);
            pass.setUniform("LumenSceneDepth", sceneDepth, nearest);
        }

        @Override public void pushDebugGroup(Supplier<String> label) { pass.pushDebugGroup(label); }
        @Override public void popDebugGroup() { pass.popDebugGroup(); }
        @Override public void writeTimestamp(GpuQueryPool pool, int index) { pass.writeTimestamp(pool, index); }
        @Override public void setUniform(String name, @Nullable GpuTextureView view, @Nullable GpuSampler sampler) { pass.setUniform(name, view, sampler); }
        @Override public void setUniform(String name, GpuBuffer value) { pass.setUniform(name, value); }
        @Override public void setUniform(String name, GpuBufferSlice value) { pass.setUniform(name, value); }
        @Override public void pushConstants(ByteBuffer value) { pass.pushConstants(value); }
        @Override public void enableScissor(int x, int y, int width, int height) { pass.enableScissor(x, y, width, height); }
        @Override public void disableScissor() { pass.disableScissor(); }
        @Override public void setVertexBuffer(int slot, @Nullable GpuBufferSlice vertexBuffer) { pass.setVertexBuffer(slot, vertexBuffer); }
        @Override public void setIndexBuffer(GpuBuffer indexBuffer, IndexType indexType) { pass.setIndexBuffer(indexBuffer, indexType); }
        @Override public void drawIndexed(int indexCount, int instanceCount, int firstIndex, int vertexOffset, int firstInstance) { pass.drawIndexed(indexCount, instanceCount, firstIndex, vertexOffset, firstInstance); }
        @Override public void multiDrawIndexed(IntBuffer drawParameters, int instanceCount, int firstInstance, int drawCount) { pass.multiDrawIndexed(drawParameters, instanceCount, firstInstance, drawCount); }
        @Override public void multiDrawIndexed(PointerBuffer firstIndexOffsets, IntBuffer indexCounts, IntBuffer vertexOffsets, int drawCount) { pass.multiDrawIndexed(firstIndexOffsets, indexCounts, vertexOffsets, drawCount); }
        @Override public void drawIndexedIndirect(GpuBufferSlice commands, int drawCount) { pass.drawIndexedIndirect(commands, drawCount); }
        @Override public <T> void drawMultipleIndexed(Collection<Draw<T>> draws, @Nullable GpuBuffer defaultIndexBuffer, @Nullable IndexType defaultIndexType, Collection<String> dynamicUniforms, T uniformArgument) {
            pass.drawMultipleIndexed(draws, defaultIndexBuffer, defaultIndexType, dynamicUniforms, uniformArgument);
        }
        @Override public void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) { pass.draw(vertexCount, instanceCount, firstVertex, firstInstance); }
        @Override public void multiDraw(IntBuffer drawParameters, int instanceCount, int firstInstance, int drawCount) { pass.multiDraw(drawParameters, instanceCount, firstInstance, drawCount); }
        @Override public void multiDraw(IntBuffer firstVertices, IntBuffer vertexCounts, int drawCount) { pass.multiDraw(firstVertices, vertexCounts, drawCount); }
        @Override public void drawIndirect(GpuBufferSlice commands, int drawCount) { pass.drawIndirect(commands, drawCount); }
        @Override public void close() { pass.close(); }
    }

    private NameTagOcclusion() {}
}
