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

public final class PackProofPipelines {
    private static final Logger LOGGER = LoggerFactory.getLogger("lumen");
    private static final Object FAILED = new Object();
    private static final Map<RenderPipeline, Object> RESOLVED = new IdentityHashMap<>();
    private static final Map<RenderPipeline, RenderPipeline> BUILT_IN_COPIES = new IdentityHashMap<>();
    private static final Map<String, Boolean> CHANGED = new ConcurrentHashMap<>();

    private static volatile long cacheGeneration;
    private static volatile long changedGeneration = Long.MIN_VALUE;
    private static long generation = Long.MIN_VALUE;
    private static @Nullable BuiltInSources builtInSources;

    private PackProofPipelines() {}

    public static void cacheCleared() { cacheGeneration++; }
    public static long cacheGeneration() { return cacheGeneration; }

    public record Adapted(RenderPipeline pipeline, ShaderType stage, Identifier packShader, UnaryOperator<String> wrap) {}

    public static @Nullable RenderPipeline get(RenderPipeline pipeline) {
        return get(pipeline, null);
    }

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

    private static RenderPipeline copy(RenderPipeline o) {
        return new RenderPipeline(Identifier.fromNamespaceAndPath(o.getLocation().getNamespace(), o.getLocation().getPath() + "_builtin"),
                o.getVertexShader(), o.getFragmentShader(), o.getShaderDefines(), o.getBindGroupLayouts(), o.getColorTargetStates(),
                o.getDepthStencilState(), o.getPolygonMode(), o.isCull(), o.getVertexFormatBindings(), o.getPrimitiveTopology(), o.getSortKey()) {};
    }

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

    public static @Nullable String builtInShader(Identifier shader, ShaderType type) {
        return builtInSources().getShader(shader, type);
    }

    private static synchronized BuiltInSources builtInSources() {
        if (builtInSources == null) builtInSources = new BuiltInSources();
        return builtInSources;
    }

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

                return text.contains("#moj_import") ? LumenIncludes.nativeShader(id, type) : text;
            } catch (IOException e) {
                LOGGER.error("Lumen: couldn't read built-in shader {}", file, e);
                return null;
            }
        }
    }
}
