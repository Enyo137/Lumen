package org.enyo.lumen.client.render;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Compiled handles for Lumen pipelines that pair a Lumen shader with a vanilla one (crowd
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
 * <p>Results, failures included, are kept until the next resource reload: Minecraft's pipeline
 * cache does not remember failures and would otherwise recompile a broken pipeline on every call.
 * Render thread only.
 */
public final class PackProofPipelines {
    private static final Logger LOGGER = LoggerFactory.getLogger("lumen");
    private static final Object FAILED = new Object();
    private static final Map<RenderPipeline, Object> RESOLVED = new IdentityHashMap<>();
    private static final Map<String, Boolean> CHANGED = new ConcurrentHashMap<>();
    private static volatile long changedGeneration = Long.MIN_VALUE;
    private static long generation = Long.MIN_VALUE;
    /** Built-in sources only; lives for the session, since those sources never change. */
    private static @Nullable PipelineCache builtIn;
    private static @Nullable BuiltInSources builtInSources;
    /** The live pack sources plus generated (adapted) shaders; replaced on every reload. */
    private static @Nullable PipelineCache adaptedCache;
    private static @Nullable GeneratedSources adaptedSources;

    private PackProofPipelines() {}

    /**
     * A variant of a pipeline whose {@code stage} shader is generated from the live (pack) text of
     * {@code packShader}. {@code pipeline} must name a unique, otherwise unused shader id for that stage.
     */
    public record Adapted(RenderPipeline pipeline, ShaderType stage, Identifier packShader, UnaryOperator<String> wrap) {}

    /** The compiled pipeline to bind, or null when it can't be compiled at all (draw it the vanilla way). */
    public static @Nullable CompiledRenderPipeline get(RenderPipeline pipeline) {
        return get(pipeline, null);
    }

    /** As {@link #get(RenderPipeline)}, trying {@code adapted} first when a pack replaced its shader. */
    public static @Nullable CompiledRenderPipeline get(RenderPipeline pipeline, @Nullable Adapted adapted) {
        long current = NativePipelines.generation();
        if (current != generation) reloaded(current);
        Object resolved = RESOLVED.get(pipeline);
        if (resolved == null) RESOLVED.put(pipeline, resolved = resolve(pipeline, adapted));
        return resolved == FAILED ? null : (CompiledRenderPipeline) resolved;
    }

    private static void reloaded(long current) {
        // A reload closed the previous pack cache's handles and sources; resolve everything again.
        RESOLVED.clear();
        if (adaptedCache != null) adaptedCache.close();
        adaptedCache = null;
        adaptedSources = null;
        generation = current;
    }

    private static Object resolve(RenderPipeline pipeline, @Nullable Adapted adapted) {
        if (adapted != null && changedByPack(adapted.packShader(), adapted.stage())) {
            CompiledRenderPipeline own = compileAdapted(adapted);
            if (own != null) return own;
        }
        try {
            CompiledRenderPipeline live = RenderSystem.getCompiledPipelineNullable(pipeline);
            if (live != null) return live;
        } catch (RuntimeException e) {
            LOGGER.warn("Lumen: {} failed with the current resource packs", pipeline.getLocation(), e);
        }
        try {
            CompiledRenderPipeline own = builtIn().get(pipeline);
            if (own != null) {
                LOGGER.warn("Lumen: a resource pack's core shaders don't fit {}; using Minecraft's built-in shaders for it", pipeline.getLocation());
                return own;
            }
        } catch (RuntimeException e) {
            LOGGER.error("Lumen: {} failed with built-in shaders", pipeline.getLocation(), e);
        }
        LOGGER.error("Lumen: couldn't compile {}; drawing those the vanilla way", pipeline.getLocation());
        return FAILED;
    }

    private static @Nullable CompiledRenderPipeline compileAdapted(Adapted adapted) {
        ShaderSource live = LumenIncludes.liveSources();
        String packText = LumenIncludes.nativeShader(adapted.packShader(), adapted.stage());
        if (live == null || packText == null) return null;
        try {
            if (adaptedCache == null) {
                adaptedSources = new GeneratedSources(live);
                adaptedCache = new PipelineCache(RenderSystem.getDevice(), adaptedSources);
            }
            adaptedSources.texts.put(adapted.pipeline().getShaders().get(adapted.stage()), adapted.wrap().apply(packText));
            CompiledRenderPipeline compiled = adaptedCache.get(adapted.pipeline());
            if (compiled != null) {
                LOGGER.info("Lumen: {} uses the resource pack's own {} ({})", adapted.pipeline().getLocation(), adapted.packShader(), adapted.stage().getName());
                return compiled;
            }
        } catch (RuntimeException e) {
            LOGGER.warn("Lumen: couldn't adapt the resource pack's {} for {}", adapted.packShader(), adapted.pipeline().getLocation(), e);
        }
        return null;
    }

    /**
     * True when the live resource packs replaced this shader (its text differs from the built-in one).
     * Any thread; answers are kept until the next resource reload.
     */
    public static boolean changedByPack(Identifier shader, ShaderType type) {
        long current = NativePipelines.generation();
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

    private static PipelineCache builtIn() {
        if (builtIn == null) builtIn = new PipelineCache(RenderSystem.getDevice(), builtInSources());
        return builtIn;
    }

    /** Generated shaders by id; everything else (shaders, includes) from the live pack sources. */
    private static final class GeneratedSources implements ShaderSource {
        private final ShaderSource live;
        final Map<Identifier, String> texts = new ConcurrentHashMap<>();

        GeneratedSources(ShaderSource live) { this.live = live; }

        @Override
        public @Nullable String getShader(Identifier id, ShaderType type) {
            String text = texts.get(id);
            return text != null ? text : live.getShader(id, type);
        }

        /** Called from shaderc's native callback: a plain map lookup in Minecraft's own sources. */
        @Override
        public @Nullable CachedIncludeSource getInclude(Identifier id) {
            return live.getInclude(id);
        }

        /** The live sources belong to Minecraft's pipeline cache, which closes them. */
        @Override
        public void close() {}
    }

    /** Minecraft's own shaders (the built-in vanilla pack) and each mod's shaders from its jar. */
    private static final class BuiltInSources implements ShaderSource {
        private final ResourceManager vanilla = Minecraft.getInstance().getVanillaPackResources().asResourceManager();
        /**
         * Read up front, as vanilla does: shaderc asks for includes from a native callback, where
         * file I/O or a first lambda linkage crashes the JVM. There it must be a plain map lookup.
         */
        private final Map<Identifier, CachedIncludeSource> includes = net.minecraft.client.renderer.ShaderManager.listAllIncludes(vanilla);

        @Override
        public @Nullable String getShader(Identifier id, ShaderType type) {
            return read(type.idConverter().idToFile(id));
        }

        @Override
        public @Nullable CachedIncludeSource getInclude(Identifier id) {
            return includes.get(id);
        }

        private @Nullable String read(Identifier file) {
            try {
                if (Identifier.DEFAULT_NAMESPACE.equals(file.getNamespace())) {
                    var resource = vanilla.getResource(file);
                    return resource.isPresent() ? resource.get().readAllAsString() : null;
                }
                try (InputStream in = PackProofPipelines.class.getClassLoader()
                        .getResourceAsStream("assets/" + file.getNamespace() + "/" + file.getPath())) {
                    return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            } catch (IOException e) {
                LOGGER.error("Lumen: couldn't read built-in shader {}", file, e);
                return null;
            }
        }

        @Override
        public void close() {
            for (CachedIncludeSource include : includes.values()) include.close();
            includes.clear();
        }
    }
}
