package org.enyo.lumen.client.crowd;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.GpuQueryPool;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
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

public final class NameTagOcclusion {
    private static final Identifier FRAGMENT = Identifier.fromNamespaceAndPath("lumen", "core/text_player_occluded");
    private static final Map<RenderPipeline, Variant> VARIANTS = new HashMap<>();
    private static @Nullable TextureTarget playerDepth;

    private static @Nullable TextureTarget sceneCopy;
    private static @Nullable GpuTextureView sceneDepth;
    private static boolean ready;

    private static java.lang.ref.WeakReference<InstancedPlayers.Frame> depthDrawnFor = new java.lang.ref.WeakReference<>(null);

    public static long framesApplied;

    public static void prepare(FeatureRenderDispatcher.PreparedFrame frame, RenderTarget main) {
        ready = false;
        if (!CrowdOptions.NAME_TAG_OCCLUSION || !InstancedPlayers.enabled()) return;
        InstancedPlayers.Frame instances = ((FrameHolder) frame).lumenCrowd$instances();
        if (instances == null || !InstancedPlayers.hasPlayers(instances)) return;
        GpuTextureView depth = main.getDepthTextureView();
        if (depth == null) return;

        if (depthDrawnFor.refersTo(instances) && sceneDepth != null && sceneCopy != null
                && sceneCopy.width == main.width && sceneCopy.height == main.height) {
            sceneCopy.copyDepthFrom(main);
            ready = true;
            return;
        }
        TextureTarget target = playerDepth;
        if (target == null) {
            playerDepth = target = new TextureTarget("Lumen player depth for name tags", main.width, main.height, true, GpuFormat.RGBA8_UNORM);
        } else if (target.width != main.width || target.height != main.height) {
            target.resize(main.width, main.height);
        }
        TextureTarget copy = sceneCopy;
        if (copy == null) {
            sceneCopy = copy = new TextureTarget("Lumen scene depth for name tags", main.width, main.height, true, GpuFormat.RGBA8_UNORM);
        } else if (copy.width != main.width || copy.height != main.height) {
            copy.resize(main.width, main.height);
        }
        copy.copyDepthFrom(main);

        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Lumen player depth for name tags",
                target.getColorTextureView(), Optional.of(new Vector4f(0f)), target.getDepthTextureView(), OptionalDouble.of(0.0))) {
            RenderSystem.bindDefaultUniforms(pass);
            InstancedPlayers.drawAll(instances, pass);
        }
        sceneDepth = copy.getDepthTextureView();
        depthDrawnFor = new java.lang.ref.WeakReference<>(instances);
        ready = true;
        framesApplied++;
    }

    public static void finish() {
        ready = false;
    }

    public static RenderPipeline pipeline(RenderPass pass, RenderPipeline pipeline) {
        if (!ready) return pipeline;
        RenderPipeline swapped = variant(pipeline);
        return swapped == null ? pipeline : swapped;
    }

    public static void bound(RenderPass pass, RenderPipeline pipeline) {
        if (!ready || playerDepth == null || sceneDepth == null || !VARIANT_PIPELINES.contains(pipeline)) return;
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        pass.bindTexture("LumenPlayerDepth", playerDepth.getDepthTextureView(), nearest);
        pass.bindTexture("LumenSceneDepth", sceneDepth, nearest);
    }

    private static final java.util.Set<RenderPipeline> VARIANT_PIPELINES = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    private static @Nullable RenderPipeline variant(RenderPipeline pipeline) {
        if (pipeline != RenderPipelines.TEXT_SEE_THROUGH && pipeline != RenderPipelines.TEXT_GRAYSCALE_SEE_THROUGH) return null;

        Variant variant = VARIANTS.computeIfAbsent(pipeline, NameTagOcclusion::variants);
        RenderPipeline resolved = org.enyo.lumen.client.render.PackProofPipelines.get(variant.standard(), variant.adapted());
        if (resolved != null) VARIANT_PIPELINES.add(resolved);
        return resolved;
    }

    private record Variant(RenderPipeline standard, org.enyo.lumen.client.render.PackProofPipelines.@Nullable Adapted adapted) {}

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
        Identifier packFragment = o.getFragmentShader();
        var adapted = new org.enyo.lumen.client.render.PackProofPipelines.Adapted(
                build(o, Identifier.fromNamespaceAndPath("lumen", "nametag_adapted/" + name), Identifier.fromNamespaceAndPath("lumen", "core/nametag_adapted/" + name)),
                ShaderType.FRAGMENT, packFragment,
                source -> org.enyo.lumen.client.render.PackShaderWrapper.wrapFragment(source, DEPTH_UNIFORMS, DEPTH_TEST));
        return new Variant(standard, adapted);
    }

    private static RenderPipeline build(RenderPipeline o, Identifier location, Identifier fragment) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(location)
                .withVertexShader(o.getVertexShader())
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
                .withSampler("LumenPlayerDepth")
                .withSampler("LumenSceneDepth")
                .build());
        ColorTargetState[] targets = o.getColorTargetStates();
        for (int i = 0; i < targets.length; i++) {
            if (targets[i] != null) builder.withColorTargetState(i, targets[i]);
            else builder.withUnusedColorTargetState(i);
        }

        builder.withDepthStencilState(Optional.ofNullable(o.getDepthStencilState()));
        VertexFormat[] bindings = o.getVertexFormatBindings();
        for (int i = 0; i < bindings.length; i++) if (bindings[i] != null) builder.withVertexBinding(i, bindings[i]);
        builder.withPrimitiveTopology(o.getPrimitiveTopology());
        return builder.build();
    }

    private NameTagOcclusion() {}
}
