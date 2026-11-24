package org.enyo.lumen.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderSource;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bindable pipelines for Lumen pipelines that pair a Lumen shader with a vanilla one (crowd
 * instancing: Lumen vertex + vanilla fragment; name-tag occlusion: vanilla vertex + Lumen fragment).
 *
 * <p>A core-shader resource pack can replace the vanilla half. Resolution, in order:
 * <ol>
 * <li><b>Adapted</b>: when the pack changed the vanilla shader that Lumen's half stands in for, the
 *     pack's own shader is wrapped (see {@link Adapted}) so the pack's effects run exactly as in
 *     vanilla, still in Lumen's fast draw.</li>
 * <li><b>Live</b>: Lumen's shader with the pack's other half, as Minecraft would compile it.</li>
 * <li><b>Built-in</b>: Minecraft's built-in shaders and Lumen's own, which no pack can change (the
 *     draw stays fast, but loses the pack's look).</li>
 * <li>null: the caller draws those things the vanilla way.</li>
 * </ol>
 *
 * <p>Minecraft 26.2 compiles a pipeline once per pipeline object, with whatever source it is first
 * given, until a resource reload clears the device's pipeline cache. So every variant is its own
 * pipeline object, precompiled here with an explicit source, and everything is resolved again
 * after each clear. Results, failures included, are kept until then. Render thread only.
 */
public final class PackProofPipelines {
    private static final Logger LOGGER = LoggerFactory.getLogger("lumen");
    private static final Object FAILED = new Object();
    private static final Map<RenderPipeline, Object> RESOLVED = new IdentityHashMap<>();
    private static final Map<RenderPipeline, RenderPipeline> BUILT_IN_COPIES = new IdentityHashMap<>();
    private static final Map<String, Boolean> CHANGED = new ConcurrentHashMap<>();
    /** Bumped whenever the device's pipeline cache is cleared (resource reloads); see PipelineGenerationMixin. */
    private static volatile long cacheGeneration;
    private static volatile long changedGeneration = Long.MIN_VALUE;
    private static long generation = Long.MIN_VALUE;
    private static @Nullable BuiltInSources builtInSources;

    private PackProofPipelines() {}

    /** Called when the device drops every compiled pipeline. */
    public static void cacheCleared() { cacheGeneration++; }
    public static long cacheGeneration() { return cacheGeneration; }

    /**
     * A variant of a pipeline whose {@code stage} shader is generated from the live (pack) text of
     * {@code packShader}. {@code pipeline} must name a unique, otherwise unused shader id for that stage.
     */
    public record Adapted(RenderPipeline pipeline, ShaderType stage, Identifier packShader, UnaryOperator<String> wrap) {}

    /** The pipeline to bind, or null when it can't be compiled at all (draw it the vanilla way). */
    public static @Nullable RenderPipeline get(RenderPipeline pipeline) {
        return get(pipeline, null);
    }

    /** As {@link #get(RenderPipeline)}, trying {@code adapted} first when a pack replaced its shader. */
    public static @Nullable RenderPipeline get(RenderPipeline pipeline, @Nullable Adapted adapted) {
        long current = cacheGeneration;
        if (current != generation) { RESOLVED.clear(); generation = current; }
        Object resolved = RESOLVED.get(pipeline);
        if (resolved == null) RESOLVED.put(pipeline, resolved = resolve(pipeline, adapted));
        return resolved == FAILED ? null : (RenderPipeline) resolved;
    }

    private static Object resolve(RenderPipeline pipeline, @Nullable Adapted adapted) {
        ShaderSource live = LumenIncludes.liveSources();
        if (adapted != null && live != null && changedByPack(adapted.packShader(), adapted.stage())) {
            String packText = live.get(adapted.packShader(), adapted.stage());
            if (packText != null) {
                Identifier generated = PipelineShaders.shader(adapted.pipeline(), adapted.stage());
                String wrapped;
                try { wrapped = adapted.wrap().apply(packText); }
                catch (RuntimeException e) { wrapped = null; LOGGER.warn("Lumen: couldn't adapt the resource pack's {} for {}", adapted.packShader(), adapted.pipeline().getLocation(), e); }
                if (wrapped != null) {
                    String text = wrapped;
                    ShaderSource source = (id, type) -> id.equals(generated) && type == adapted.stage() ? text : live.get(id, type);
                    if (compiles(adapted.pipeline(), source)) {
                        LOGGER.info("Lumen: {} uses the resource pack's own {} ({})", adapted.pipeline().getLocation(), adapted.packShader(), adapted.stage().getName());
                        return adapted.pipeline();
                    }
                }
            }
        }
        if (live != null && compiles(pipeline, live)) return pipeline;
        RenderPipeline copy = BUILT_IN_COPIES.computeIfAbsent(pipeline, PackProofPipelines::copy);
        if (compiles(copy, builtInSources()::getShader)) {
            LOGGER.warn("Lumen: a resource pack's core shaders don't fit {}; using Minecraft's built-in shaders for it", pipeline.getLocation());
            return copy;
        }
        LOGGER.error("Lumen: couldn't compile {}; drawing those the vanilla way", pipeline.getLocation());
        return FAILED;
    }

    private static boolean compiles(RenderPipeline pipeline, ShaderSource source) {
        try {
            return RenderSystem.getDevice().precompilePipeline(pipeline, source).isValid();
        } catch (RuntimeException e) {
            LOGGER.warn("Lumen: {} failed to compile", pipeline.getLocation(), e);
            return false;
        }
    }

    /** The same pipeline under its own identity, so the device compiles it again from other sources. */
    private static RenderPipeline copy(RenderPipeline o) {
        return new RenderPipeline(Identifier.fromNamespaceAndPath(o.getLocation().getNamespace(), o.getLocation().getPath() + "_builtin"),
                o.getVertexShader(), o.getFragmentShader(), o.getShaderDefines(), o.getBindGroupLayouts(), o.getColorTargetStates(),
                o.getDepthStencilState(), o.getPolygonMode(), o.isCull(), o.getVertexFormatBindings(), o.getPrimitiveTopology(), o.getSortKey()) {};
    }

    /**
     * True when the live resource packs replaced this shader (its text differs from the built-in one).
     * Any thread; answers are kept until the next resource reload.
     */
    public static boolean changedByPack(Identifier shader, ShaderType type) {
        long current = cacheGeneration;
        if (current != changedGeneration) {
            synchronized (CHANGED) {
                if (current != changedGeneration) { CHANGED.clear(); changedGeneration = current; }
            }
        }
        return CHANGED.computeIfAbsent(type.getName() + " " + shader, key -> {
            String live = LumenIncludes.nativeShader(shader, type);
            return live != null && !live.equals(builtInSources().getShader(shader, type));
        });
    }

    /** Minecraft's (or a mod's own) unmodified shader text, ignoring resource packs; null if absent. */
    public static @Nullable String builtInShader(Identifier shader, ShaderType type) {
        return builtInSources().getShader(shader, type);
    }

    private static synchronized BuiltInSources builtInSources() {
        if (builtInSources == null) builtInSources = new BuiltInSources();
        return builtInSources;
    }

    /**
     * Minecraft's own shaders, loaded from the built-in vanilla pack the way ShaderManager loads them
     * (imports expanded), and each mod's shaders from its jar for other namespaces.
     */
    private static final class BuiltInSources {
        private final Map<String, String> vanilla = new HashMap<>();

        BuiltInSources() {
            var client = Minecraft.getInstance();
            var resources = new net.minecraft.server.packs.resources.MultiPackResourceManager(net.minecraft.server.packs.PackType.CLIENT_RESOURCES, java.util.List.of(client.getVanillaPackResources()));
            var configs = ((org.enyo.lumen.mixin.client.ShaderManagerPrepareAccess) client.getShaderManager())
                    .lumen$prepare(resources, net.minecraft.util.profiling.InactiveProfiler.INSTANCE);
            for (Map.Entry<?, String> entry : configs.shaderSources().entrySet()) {
                var key = (org.enyo.lumen.mixin.client.ShaderSourceKeyAccess) entry.getKey();
                vanilla.put(key.lumen$type().getName() + " " + key.lumen$id(), entry.getValue());
            }
        }

        @Nullable String getShader(Identifier id, ShaderType type) {
            if (Identifier.DEFAULT_NAMESPACE.equals(id.getNamespace())) return vanilla.get(type.getName() + " " + id);
            Identifier file = type.idConverter().idToFile(id);
            try (InputStream in = PackProofPipelines.class.getClassLoader()
                    .getResourceAsStream("assets/" + file.getNamespace() + "/" + file.getPath())) {
                if (in == null) return null;
                String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                // A mod shader's imports name Minecraft's includes; the live loader already expanded them.
                return text.contains("#moj_import") ? LumenIncludes.nativeShader(id, type) : text;
            } catch (IOException e) {
                LOGGER.error("Lumen: couldn't read built-in shader {}", file, e);
                return null;
            }
        }
    }
}
