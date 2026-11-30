package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.ResourceHandle;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class PostMarkerSpecialization {
    private static final Logger LOGGER = LoggerFactory.getLogger("lumen");
    public static volatile boolean ENABLED = !"false".equals(System.getProperty("lumen.post.markerSpecialization"));

    static final int REGION_WIDTH = 512, REGION_HEIGHT = 32;
    private static final int SLOTS = 4;
    private static final Map<PostPass, State> STATES = new WeakHashMap<>();
    private static int generated;

    private PostMarkerSpecialization() {}

    private static final class Slot {
        final GpuBuffer[] buffers;
        int pending;
        long frame;
        boolean clear;
        Slot(int count) { buffers = new GpuBuffer[count]; }
    }

    private static final class State {
        final @Nullable RenderPipeline specialized;
        final List<PostPass.TargetInput> inputs;
        final long generation;
        final Slot[] slots = new Slot[SLOTS];
        long frames, acceptedFrame = -1;
        int transitions;
        boolean clear;
        State(@Nullable RenderPipeline specialized, List<PostPass.TargetInput> inputs, long generation) {
            this.specialized = specialized; this.inputs = inputs; this.generation = generation;
        }
        void close() {
            for (Slot slot : slots) if (slot != null) for (GpuBuffer buffer : slot.buffers) if (buffer != null) buffer.close();
        }
    }

    public static RenderPipeline choose(PostPass pass, RenderPipeline pipeline, List<PostPass.Input> inputs, String name) {
        if (!ENABLED) return pipeline;
        State state = state(pass, pipeline, inputs, name);
        return state.specialized != null && state.clear ? state.specialized : pipeline;
    }

    public static void afterPass(PostPass pass, Map<Identifier, ResourceHandle<RenderTarget>> targets) {
        State state = STATES.get(pass);
        if (state == null || state.specialized == null) return;
        long frame = state.frames++;
        Slot slot = null;
        for (int i = 0; i < SLOTS; i++) {
            if (state.slots[i] == null) state.slots[i] = new Slot(state.inputs.size() * 2);
            if (state.slots[i].pending == 0) { slot = state.slots[i]; break; }
        }
        if (slot == null) return;
        var textures = new ArrayList<GpuTexture>();
        for (PostPass.TargetInput input : state.inputs) {
            GpuTexture texture = input.texture(targets).texture();
            if (texture.getFormat() != GpuFormat.RGBA8_UNORM || (texture.usage() & GpuTexture.USAGE_COPY_SRC) == 0) { state.clear = false; return; }
            textures.add(texture);
        }
        Slot target = slot;
        target.frame = frame;
        target.clear = true;
        target.pending = textures.size() * 2;
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        for (int i = 0; i < textures.size(); i++) {
            GpuTexture texture = textures.get(i);
            int width = Math.min(REGION_WIDTH, texture.getWidth(0)), height = Math.min(REGION_HEIGHT, texture.getHeight(0));
            int[] rows = {0, texture.getHeight(0) - height};
            for (int end = 0; end < 2; end++) {
                int index = i * 2 + end;
                long size = (long) width * height * 4;
                if (target.buffers[index] == null || target.buffers[index].size() < size) {
                    if (target.buffers[index] != null) target.buffers[index].close();
                    target.buffers[index] = RenderSystem.getDevice().createBuffer(() -> "Lumen post marker readback",
                            GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, size);
                }
                GpuBuffer buffer = target.buffers[index];
                encoder.copyTextureToBuffer(texture, buffer, 0L, () -> {
                    try (var mapped = buffer.map(true, false)) {
                        if (!allZero(mapped.data(), size)) target.clear = false;
                    } catch (RuntimeException e) {
                        target.clear = false;
                    }
                    if (--target.pending == 0 && target.frame > state.acceptedFrame) {
                        state.acceptedFrame = target.frame;
                        if (state.clear != target.clear && state.transitions++ < 8)
                            LOGGER.info("Lumen: post markers {} (frame {}, readback lag {} frames)", target.clear ? "clear: cheap variant" : "present: pack's shader", target.frame, state.frames - target.frame);
                        state.clear = target.clear;
                    }
                }, 0, 0, rows[end], width, height);
            }
        }
    }

    public static int[] status() {
        int variants = 0, bound = 0;
        for (State state : STATES.values()) if (state.specialized != null) { variants++; if (state.clear) bound++; }
        return new int[]{variants, bound};
    }

    public static void release(PostPass pass) {
        State state = STATES.remove(pass);
        if (state != null) state.close();
    }

    private static boolean allZero(ByteBuffer data, long size) {
        int end = (int) Math.min(size, data.remaining());
        int i = data.position();
        for (; i + 8 <= end; i += 8) if (data.getLong(i) != 0L) return false;
        for (; i < end; i++) if (data.get(i) != 0) return false;
        return true;
    }

    private static State state(PostPass pass, RenderPipeline pipeline, List<PostPass.Input> inputs, String name) {
        State state = STATES.get(pass);
        long generation = PackProofPipelines.cacheGeneration();
        if (state != null && state.generation == generation) return state;
        if (state != null) state.close();
        state = analyse(pipeline, inputs, name, generation);
        STATES.put(pass, state);
        return state;
    }

    private static State analyse(RenderPipeline pipeline, List<PostPass.Input> inputs, String name, long generation) {
        Identifier fragment = pipeline.getFragmentShader();
        var none = new State(null, List.of(), generation);
        if (fragment == null || !PackProofPipelines.changedByPack(fragment, ShaderType.FRAGMENT)) return none;
        String text = LumenIncludes.nativeShader(fragment, ShaderType.FRAGMENT);
        if (text == null) return none;
        var marked = new ArrayList<PostPass.TargetInput>();
        var samplers = new ArrayList<String>();
        for (PostPass.Input input : inputs) {
            if (!(input instanceof PostPass.TargetInput target) || target.depthBuffer()) continue;
            String sampler = target.samplerName() + "Sampler";
            if (fetches(sampler).matcher(text).find() && declaration(sampler).matcher(text).find()) {
                marked.add(target);
                samplers.add(sampler);
            }
        }
        if (marked.isEmpty()) return none;
        Identifier id = Identifier.fromNamespaceAndPath("lumen", "post_marker/" + fragment.getPath().replace('/', '_') + "_" + generated++);
        RenderPipeline copy = new RenderPipeline(Identifier.fromNamespaceAndPath("lumen", id.getPath()), pipeline.getVertexShader(), id,
                pipeline.getShaderDefines(), pipeline.getBindGroupLayouts(), pipeline.getColorTargetStates(), pipeline.getDepthStencilState(),
                pipeline.getPolygonMode(), pipeline.isCull(), pipeline.getVertexFormatBindings(), pipeline.getPrimitiveTopology(), pipeline.getSortKey()) {};
        var adapted = new PackProofPipelines.Adapted(copy, ShaderType.FRAGMENT, fragment, source -> specialize(source, samplers));
        RenderPipeline resolved = PackProofPipelines.get(pipeline, adapted);
        if (resolved != copy) {
            LOGGER.info("Lumen: couldn't build a marker-clear variant of {} ({}); the pack's shader is used as it is", name, fragment);
            return none;
        }
        LOGGER.info("Lumen: {} ({}) reads marker texels from {}; while they're empty a cheaper exact variant is used", name, fragment, samplers);
        return new State(copy, List.copyOf(marked), generation);
    }

    private static Pattern fetches(String sampler) { return Pattern.compile("\\btexelFetch\\s*\\(\\s*" + sampler + "\\s*,"); }
    private static Pattern declaration(String sampler) { return Pattern.compile("(?m)^\\h*uniform\\s+sampler2D\\s+" + sampler + "\\s*;"); }

    static String specialize(String source, List<String> samplers) {
        String result = source;
        for (String sampler : samplers) {
            result = fetches(sampler).matcher(result).replaceAll("lumen_markerFetch_" + sampler + "(");

            String helper = "\nvec4 lumen_markerFetch_" + sampler + "(ivec2 p, int lod) {\n"
                    + "    // Lumen: this region is known to be clear (all zero) whenever this variant is bound.\n"
                    + "    if (lod == 0 && p.x >= 0 && p.x < " + REGION_WIDTH + " && p.y >= 0 && p.y < " + REGION_HEIGHT + ") return vec4(0.0);\n"
                    + "    return texelFetch(" + sampler + ", p, lod);\n}\n";
            Matcher declared = declaration(sampler).matcher(result);
            if (!declared.find()) throw new IllegalStateException("No sampler2D declaration for " + sampler);
            result = result.substring(0, declared.end()) + helper + result.substring(declared.end());
        }

        Matcher loops = LITERAL_LOOP.matcher(result);
        if (loops.find()) {
            result = LITERAL_LOOP.matcher(result).replaceAll("[[unroll]] $0");
            result = result.replaceFirst("(?m)^(\\h*#version[^\\r\\n]*\\R)", "$1#extension GL_EXT_control_flow_attributes : enable\n");
        }
        return result;
    }

    private static final Pattern LITERAL_LOOP = Pattern.compile("\\bfor\\s*\\(\\s*int\\s+(\\w+)\\s*=\\s*\\d+\\s*;\\s*\\1\\s*<=?\\s*\\d+\\s*;");
}
