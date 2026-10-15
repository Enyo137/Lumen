package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import com.mojang.renderpearl.util.ShaderCompileException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/**
 * Lumen owns its compiled pipelines on 26.3: Minecraft's pipeline cache only knows vanilla shader
 * sources. Programs compile on the shader pool (sources, SPIR-V and the Vulkan pipeline), so loading
 * keeps every core busy like Iris. Pipelines with identical code, state and descriptor layouts share
 * one native object across dimensions; each logical pipeline still gets its own compiled handle so
 * the pass hook binds that dimension's storage and mesh descriptors.
 */
public final class NativePipelines {
    private NativePipelines(){}
    private static final class Shared {
        final Object key;final com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline backend;final FrontendRenderPipeline template;int references;
        Shared(Object key,FrontendRenderPipeline template){this.key=key;this.template=template;this.backend=(com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline)template.backendRenderPipeline();}
    }
    private record Installed(FrontendRenderPipeline compiled,Shared shared,long generation){}
    // Shared native objects; compile-pool tasks look them up, so access is synchronized.
    private static final Map<Object,CompletableFuture<Shared>> SHARED=new HashMap<>();
    // Render thread only.
    private static final Map<RenderPipeline,Installed> INSTALLED=new IdentityHashMap<>();
    private static final Map<RenderPipeline,CompletableFuture<Shared>> PENDING=new IdentityHashMap<>();
    private static final Map<CompiledRenderPipeline,RenderPipeline> LOGICAL=Collections.synchronizedMap(new IdentityHashMap<>());
    private static volatile long generation;
    private static long reuseHits;

    // Vanilla compiled handles seen by RenderSystem, so pass hooks can recover the pipeline a draw selected.
    private static final Map<CompiledRenderPipeline,RenderPipeline> VANILLA=new IdentityHashMap<>();
    public static void vanilla(CompiledRenderPipeline compiled,RenderPipeline pipeline){if(!LOGICAL.containsKey(compiled))VANILLA.putIfAbsent(compiled,pipeline);}
    /** The pipeline a compiled handle was resolved from: Lumen's logical pipeline or Minecraft's own. */
    public static RenderPipeline source(CompiledRenderPipeline compiled){var logical=LOGICAL.get(compiled);return logical!=null?logical:VANILLA.get(compiled);}

    /** Resource reloads can change native shader text that Lumen adapts; programs recompile on next use. */
    public static void reloaded(){generation++;VANILLA.clear();}
    public static long generation(){return generation;}
    public static long reuseHits(){return reuseHits;}

    /** The compiled pipeline Lumen installed for a logical pipeline, or null. */
    public static CompiledRenderPipeline get(RenderPipeline pipeline){var installed=INSTALLED.get(pipeline);return installed==null?null:installed.compiled();}
    public static CompiledRenderPipeline require(RenderPipeline pipeline){
        var compiled=get(pipeline);
        if(compiled==null)throw new IllegalStateException("Lumen pipeline was not compiled: "+pipeline.getLocation());
        return compiled;
    }
    /** The compiled handle for a pipeline chosen by a pass hook: Lumen's own, or Minecraft's for vanilla pipelines. */
    public static CompiledRenderPipeline resolve(RenderPipeline pipeline){
        var compiled=get(pipeline);
        return compiled!=null?compiled:RenderSystem.getCompiledPipeline(pipeline);
    }
    /** The logical Lumen pipeline a compiled handle belongs to; null for Minecraft's own pipelines. */
    public static RenderPipeline logical(CompiledRenderPipeline compiled){return LOGICAL.get(compiled);}
    public static boolean current(RenderPipeline pipeline){var installed=INSTALLED.get(pipeline);return installed!=null&&installed.generation()==generation&&!installed.compiled().isClosed();}

    /** Starts compiling on the shader pool; {@link #compile} later joins it. */
    public static void prewarm(RenderPipeline pipeline,Supplier<LumenPipelineBuilder.Sources> sources){
        RenderSystem.assertOnRenderThread();
        drainOrphans();
        if(current(pipeline)||PENDING.containsKey(pipeline))return;
        PENDING.put(pipeline,start(pipeline,sources));
    }
    /** Installs the compiled pipeline, joining a prewarm when one is running. Throws when compilation fails. */
    public static CompiledRenderPipeline compile(RenderPipeline pipeline,Supplier<LumenPipelineBuilder.Sources> sources){
        RenderSystem.assertOnRenderThread();
        if(current(pipeline))return get(pipeline);
        var future=PENDING.remove(pipeline);
        if(future==null)future=start(pipeline,sources);
        Shared shared;
        try{shared=future.join();}
        catch(CompletionException failure){
            var cause=failure.getCause();
            if(cause instanceof RuntimeException runtime)throw runtime;
            if(cause instanceof Error error)throw error;
            throw new IllegalStateException("Shader compilation failed: "+pipeline.getLocation()+": "+cause.getMessage(),cause);
        }
        var previous=INSTALLED.remove(pipeline);
        var template=shared.template;
        // A distinct handle per logical pipeline; the native pipeline is shared.
        var compiled=new FrontendRenderPipeline(template.name(),template.backendRenderPipeline(),template.vertexFormats(),template.uniformIndices(),
            template.uniforms(),template.colorTargetStates(),template.wantsDepthTexture(),template.pushConstantSize());
        INSTALLED.put(pipeline,new Installed(compiled,shared,generation));LOGICAL.put(compiled,pipeline);
        if(previous!=null)release(previous);
        return compiled;
    }
    /** Releases a logical pipeline; the native object is destroyed (deferred) when no dimension uses it. */
    public static void retire(RenderPipeline pipeline){
        var pending=PENDING.remove(pipeline);
        if(pending!=null)ORPHANS.add(pending);
        drainOrphans();
        var installed=INSTALLED.remove(pipeline);
        if(installed!=null)release(installed);
    }
    /** Prewarms whose pipeline was retired first; released on the render thread once they finish. */
    private static final List<CompletableFuture<Shared>> ORPHANS=new ArrayList<>();
    private static void drainOrphans(){
        ORPHANS.removeIf(future->{
            if(!future.isDone())return false;
            if(!future.isCompletedExceptionally())releaseShared(future.join());
            return true;
        });
    }
    private static void release(Installed installed){LOGICAL.remove(installed.compiled());releaseShared(installed.shared());}
    private static void releaseShared(Shared shared){
        synchronized(SHARED){
            if(--shared.references>0)return;
            SHARED.remove(shared.key);
        }
        // VulkanRenderPipeline.close queues the native destruction behind in-flight frames.
        shared.backend.close();
    }

    private static CompletableFuture<Shared> start(RenderPipeline pipeline,Supplier<LumenPipelineBuilder.Sources> sources){
        // Registry state belongs to the render thread; capture it before handing work to the pool.
        var layout=LumenPipelineBuilder.Layout.of(pipeline);
        var graph=ComputeGraph.graphics(pipeline);int images=graph==null?-1:graph.descriptorImageCount();
        var extras=LegacyGraphicsStages.registered(pipeline)?LegacyGraphicsStages.supplier(pipeline):null;
        return CompletableFuture.supplyAsync(()->{
            var resolved=sources.get();
            if(extras!=null)resolved=new LumenPipelineBuilder.Sources(resolved.vertex(),resolved.fragment(),extras.get());
            var key=EquivalentPipelines.key(pipeline,resolved,images);
            CompletableFuture<Shared> owner;boolean build;
            synchronized(SHARED){
                owner=SHARED.get(key);build=owner==null;
                if(build){owner=new CompletableFuture<>();SHARED.put(key,owner);}
            }
            if(!build){
                var shared=owner.join();
                synchronized(SHARED){shared.references++;reuseHits++;}
                return shared;
            }
            try{
                var shared=new Shared(key,LumenPipelineBuilder.build(pipeline,resolved,layout));
                synchronized(SHARED){shared.references++;}
                owner.complete(shared);return shared;
            }catch(ShaderCompileException|RuntimeException|Error failure){
                synchronized(SHARED){SHARED.remove(key,owner);}
                var reported=failure instanceof ShaderCompileException compile?new IllegalStateException("Shader compilation failed: "+pipeline.getLocation()+": "+compile.getMessage(),compile):failure;
                owner.completeExceptionally(reported);
                if(reported instanceof RuntimeException runtime)throw runtime;
                throw (Error)reported;
            }
        },ShaderBinaryCache.executor());
    }
    /** Pipelines currently installed, for diagnostics. */
    public static List<RenderPipeline> installed(){return new ArrayList<>(INSTALLED.keySet());}
}
