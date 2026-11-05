package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Ordered native Vulkan pass graph, with explicit named resources and frame history. */
public final class VulkanPackRenderer implements AutoCloseable {
    private static final java.util.concurrent.atomic.AtomicLong GENERATION = new java.util.concurrent.atomic.AtomicLong();
    private final String generation = "pack/generation_" + GENERATION.incrementAndGet();
    private final NativeShaderPack pack;
    private final boolean legacyFogClear;
    private final NativeCompilation compilation = new NativeCompilation();
    private final Set<String> snapshotSources = new java.util.HashSet<>();
    private final Set<String> legacyInputSources = new java.util.HashSet<>();
    private final Map<List<String>,Set<String>> feedbackSources=new HashMap<>();
    public boolean legacyPack(){return pack.legacy()!=null;}
    private final List<ShaderProgram> programs = new ArrayList<>();
    private final Map<String, NamedTarget> targets = new LinkedHashMap<>();
    private final Map<String, StaticTexture> textures = new LinkedHashMap<>();
    private record MipKey(GpuFormat format,boolean even) {}
    private final Map<MipKey, ShaderProgram> mipPrograms = new LinkedHashMap<>();
    private final Map<GpuFormat,Boolean> linearMipFormats=new java.util.EnumMap<>(GpuFormat.class);
    private final Map<String, StaticTexture> snapshots = new LinkedHashMap<>();
    private final java.util.Set<String> captured = new java.util.HashSet<>();
    private final ShaderProgram present;
    private final FrameUniforms uniforms = new FrameUniforms();
    private final ShadowRenderer shadows;
    private final PbrTextures materials;
    private final LegacyMaterialMap legacyMaterialIds;
    private final LegacyDrawInputs drawMaterials=new LegacyDrawInputs();
    public void bindDrawMaterial(RenderPass pass,int id){if(pack.legacy()!=null)drawMaterials.bind(pass,id);}
    private final DistantRenderer distant;
    private final DistantHorizonsRenderer horizons;
    private ComputeGraph compute;
    private StaticTexture translucentDepth;
    private final List<StaticTexture> peeledDepths=new ArrayList<>();
    private final Map<Integer,Map<com.mojang.renderpearl.api.pipeline.RenderPipeline,TerrainProgram>> peeledPrograms=new LinkedHashMap<>();
    public int surfaceLayerCount(){return pack.translucent()==null?0:pack.translucent().surfaceLayers();}
    private StaticTexture surfaceDepth(int layer){return layer==0?translucentDepth:peeledDepths.get(layer-1);}
    private static String surfaceTarget(String name,int layer){return layer==0?name:"_lumen_layer_"+layer+"_"+name;}
    private boolean translucentChecked;
    private final Map<com.mojang.renderpearl.api.pipeline.RenderPipeline,TerrainProgram> surfacePrograms=new java.util.IdentityHashMap<>();
    private int sceneWidth, sceneHeight;
    private boolean historyValid;
    private boolean resetRequested;
    private boolean watchingWorld;
    private boolean framePrepared;
    private final Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, TerrainProgram> terrainPrograms = new java.util.IdentityHashMap<>();
    private record GeometryKey(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,int materialId){}
    private final Map<GeometryStage, Map<GeometryKey, GeometryProgram>> geometryPrograms = new java.util.EnumMap<>(GeometryStage.class);
    private final Map<com.mojang.renderpearl.api.pipeline.RenderPipeline,TerrainProgram> terrainPipelines=new java.util.IdentityHashMap<>();
    private StaticTexture legacyWhite;
    private StaticTexture legacyShadowEmpty;
    private com.mojang.renderpearl.api.textures.GpuSampler legacyCompareNearest,legacyCompareLinear;
    private StaticTexture legacyDepth;
    private ShaderProgram legacyDepthProgram;
    private ShaderProgram legacyDepthConversion;
    private final Map<String,StaticTexture> legacyDepthViews=new LinkedHashMap<>();
    private final Map<RenderPass,java.util.Set<String>> legacyFeedback=new java.util.IdentityHashMap<>();
    private final Map<com.mojang.renderpearl.api.pipeline.RenderPipeline, GeometryProgram> geometryPipelines = new java.util.IdentityHashMap<>();
    private final java.util.Set<GeometryStage> geometryObserved = java.util.EnumSet.noneOf(GeometryStage.class);

    private static final boolean GEOMETRY_DIAGNOSTICS=Boolean.getBoolean("lumen.geometrySmokeTest")||Boolean.getBoolean("lumen.packMatrixDiagnostics");
    private static final boolean PACK_MATRIX_DIAGNOSTICS=Boolean.getBoolean("lumen.packMatrixDiagnostics");
    // Smoke tests read raw depth snapshots back; production only needs the converted copies.
    private static final boolean KEEP_DEPTH_SNAPSHOTS=PACK_MATRIX_DIAGNOSTICS||Boolean.getBoolean("lumen.solasSmokeTest");
    private static final Set<String> WORLD_SNAPSHOTS=Set.of("WorldColor","WorldDepth","OpaqueColor","OpaqueDepth","HandColor");
    private static final Set<String> SCENE_DEPTHS=Set.of("SceneDepth","OpaqueDepth","WorldDepth");
    private static final Set<String> SHADOW_DEPTHS=Set.of("ShadowDepth","ShadowDepthCompare","ShadowOpaqueDepth","ShadowOpaqueDepthCompare");
    private static final Set<String> ATLASES=Set.of("NormalAtlas","SpecularAtlas","BlockAtlas");
    private static final Set<String> DIAGNOSTIC_PASSES=Set.of("deferred5","composite","composite1","composite21","composite48","composite49","composite50");
    /** Pack-static data derived once instead of rescanned every frame. */
    private final Map<String,int[]> stagePasses=new java.util.HashMap<>();
    private final java.util.EnumSet<GeometryStage> enabledGeometry=java.util.EnumSet.noneOf(GeometryStage.class);
    private final List<String> requiredSnapshots;
    private final List<String> geometryOutputs;
    private final boolean opaqueSnapshotNeeded;
    /** Per-pass bindings, viewport and flips; rebuilt when targets are reallocated. */
    private PassPlan[] passPlans;
    private boolean copyStatsLogged;
    private final Map<String,InputPlan[]> legacyStagePlans=new java.util.HashMap<>();
    /** Feedback copies stay valid until a fullscreen pass, compute dispatch or frame start rewrites the target. */
    private final Map<String,Long> frozenGeneration=new java.util.HashMap<>();
    private long writeGeneration;
    private final Map<String,Long> targetWrites=new java.util.HashMap<>();
    private Object emptyDepthCleared;
    private record InputPlan(String name,String source,boolean linear,boolean repeat,boolean compare,boolean originalDepth){
        static InputPlan of(String name,NativeShaderPack.Input input,NativeShaderPack pack,boolean linearOverride){
            boolean linear=input.linear(),repeat=false;
            if(input.source().startsWith("texture:")){var asset=pack.textures().get(input.source().substring(8));linear=linearOverride?linear|asset.linear():asset.linear();repeat=asset.repeat();}
            return new InputPlan(name,input.source(),linear,repeat,input.source().endsWith("Compare"),pack.legacy()!=null&&originalDepthSampler(name,input.source()));
        }
    }
    private record PassPlan(InputPlan[] inputs,int vx,int vy,int vw,int vh,List<NamedTarget> outputs,List<NamedTarget> flips,boolean copyBeforeWrite,List<String> outputNames,GpuTextureView[] views,List<NamedTarget> preserve){}

    private final GpuResourceDomain resources;
    private final SharedResourcePool<Object,PbrTextures>.Lease materialLease;
    public GpuResourceDomain resources(){return resources;}
    public VulkanPackRenderer(NativeShaderPack pack) {this(pack,new GpuResourceDomain());}
    public VulkanPackRenderer(NativeShaderPack pack,GpuResourceDomain resources) {
        this.resources=resources;
        this.pack = pack;
        legacyFogClear=pack.legacy()!=null&&!org.enyo.lumen.client.pack.LegacyDrawPrograms.directives(pack.legacy()).containsKey("colortex0ClearColor");
        for (var pass : pack.passes()) for (var input : pass.inputs().values()) {
            snapshotSources.add(input.source());
            if (input.source().equals("SceneDepth")) snapshotSources.add("WorldDepth");
        }
        if (pack.legacy() != null) for (var inputs : pack.legacy().stageInputs().values())
            for (var input : inputs.values()) legacyInputSources.add(input.source());
        snapshotSources.addAll(legacyInputSources);
        // Deferred programs sample depthtex0/2 before the complete world snapshot.
        // Capture opaque depth even when the pack never explicitly asks for depthtex1.
        if(pack.legacy()!=null&&(snapshotSources.contains("SceneDepth")||snapshotSources.contains("WorldDepth")))snapshotSources.add("OpaqueDepth");
        if (pack.translucent() != null) snapshotSources.addAll(Set.of("OpaqueColor", "OpaqueDepth"));
        legacyMaterialIds=pack.legacy()==null?null:new LegacyMaterialMap(pack.legacy().properties());
        uniforms.configure(pack);
        distant=pack.geometry().containsKey("distantTerrain")?new DistantRenderer(generation,pack):null;
        horizons=DistantHorizonsRenderer.create(generation,pack);
        materialLease=pack.materials()==null?null:resources.materials(pack);
        materials=materialLease==null?null:materialLease.value();
        shadows = pack.shadow() == null ? null : new ShadowRenderer(generation, pack,this);
        for (int index = 0; index < pack.passes().size(); index++) programs.add(pack.passes().get(index).compute()!=null?null:new ShaderProgram(generation, index, pack.passes().get(index), pack));
        present = new ShaderProgram(generation + "/present", ShaderProgram.FULLSCREEN_VERTEX, ShaderProgram.COPY_FRAGMENT,
                List.of("Source"), List.of(GpuFormat.RGBA8_UNORM), false);
        watchingWorld=distant!=null||pack.materials()!=null&&pack.materials().worldData()!=null||pack.images().containsKey(LegacyMaterialVolume.SECTIONS);
        var stages=new java.util.HashMap<String,List<Integer>>();
        for(int index=0;index<pack.passes().size();index++)stages.computeIfAbsent(pack.passes().get(index).stage(),ignored->new ArrayList<>()).add(index);
        stages.forEach((stage,indices)->stagePasses.put(stage,indices.stream().mapToInt(Integer::intValue).toArray()));
        for(var stage:GeometryStage.values())if(computeGeometryEnabled(stage))enabledGeometry.add(stage);
        var required=new java.util.LinkedHashSet<String>();
        for(var pass:pack.passes())for(var input:pass.inputs().values()){
            String source=input.source().equals("SceneDepth")?"WorldDepth":input.source();
            if(WORLD_SNAPSHOTS.contains(source))required.add(source);
        }
        requiredSnapshots=List.copyOf(required);
        geometryOutputs=pack.geometry().values().stream().flatMap(stage->stage.outputs().stream()).distinct().toList();
        // Original packs read depthtex0-2 through converted copies. The raw opaque snapshot
        // is only sampled by translucent materials or by inputs outside depthtex0-2.
        boolean opaqueRaw=pack.legacy()==null||pack.translucent()!=null;
        for(var pass:pack.passes())if(pass.compute()==null)for(var input:pass.inputs().entrySet())
            if(input.getValue().source().equals("OpaqueDepth")&&!originalDepthSampler(input.getKey(),"OpaqueDepth"))opaqueRaw=true;
        if(pack.legacy()!=null)for(var inputs:pack.legacy().stageInputs().values())for(var input:inputs.entrySet())
            if(input.getValue().source().equals("OpaqueDepth")&&!originalDepthSampler(input.getKey(),"OpaqueDepth"))opaqueRaw=true;
        opaqueSnapshotNeeded=opaqueRaw||KEEP_DEPTH_SNAPSHOTS;
        if(watchingWorld)WorldGeometryChanges.watch();
    }
    private int[] stage(String name){return stagePasses.getOrDefault(name,new int[0]);}

    private static Object checkedDevice;
    private static boolean checkedVulkan;
    /** Queried for every tagged render type; the backend cannot change while a device exists. */
    public static boolean isVulkan() {
        var device = RenderSystem.tryGetDevice();
        if (device == null) return false;
        if (device != checkedDevice) {
            checkedVulkan = device.getDeviceInfo().backendName().toLowerCase(Locale.ROOT).contains("vulkan");
            checkedDevice = device;
        }
        return checkedVulkan;
    }

    public void compile() {
        RenderSystem.assertOnRenderThread();
        if (compilation.valid()) return;
        initializeGraph(false);
        if (compute != null) while (!compute.prepareProgramStep()) { }
        // Start every pipeline on the compile pool, then install them in order.
        programs.stream().filter(java.util.Objects::nonNull).forEach(ShaderProgram::prewarm);
        present.prewarm();
        mipPrograms.values().forEach(ShaderProgram::prewarm);
        programs.stream().filter(java.util.Objects::nonNull).forEach(ShaderProgram::compile);
        present.compile();
        mipPrograms.values().forEach(ShaderProgram::compile);
        compilation.compiled();
    }

    private void initializeGraph(boolean incremental) {
        if (!isVulkan()) throw new IllegalStateException("Lumen shaders require Minecraft's Vulkan renderer.");
        if (pack.legacy() != null && !pack.legacy().runtimeBlockers().isEmpty()) {
            throw new IllegalStateException("This original pack still needs Lumen compatibility for " + String.join(", ", pack.legacy().runtimeBlockers()) + ". Its files have not been changed.");
        }
        if(pack.translucent()!=null&&!translucentChecked) {
            var backend=(com.mojang.renderpearl.backend.vulkan.VulkanDevice)((org.enyo.lumen.mixin.client.GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend();
            try(var stack=org.lwjgl.system.MemoryStack.stackPush()) {
                var features=org.lwjgl.vulkan.VkPhysicalDeviceFeatures.calloc(stack);
                org.lwjgl.vulkan.VK12.vkGetPhysicalDeviceFeatures(backend.vkDevice().getPhysicalDevice(),features);
                if(!features.independentBlend())throw new IllegalStateException("Dedicated translucent materials require independent MRT blending.");
                translucentChecked=true;
            }
        }
        if(compute==null&&(!pack.images().isEmpty()||!org.enyo.lumen.client.pack.LegacyResources.buffers(pack).isEmpty()||pack.legacy()!=null&&pack.terrain()!=null||pack.passes().stream().anyMatch(pass->pass.compute()!=null))) {
            compute=new ComputeGraph(pack, incremental);
            compute.inputWritten(this::storageInputWritten);
            programs.stream().filter(java.util.Objects::nonNull).forEach(program->compute.register(program.pipeline));
            if(distant!=null)distant.register(compute);
            if(horizons!=null)horizons.register(compute);
            // Material pipelines register once when created; catch any created before the graph existed.
            terrainPipelines.keySet().forEach(compute::register);geometryPipelines.keySet().forEach(compute::register);
            if(shadows!=null)shadows.registerPipelines(compute);
        }
    }

    /** Prepare world-independent resources while selecting the pack, before gameplay resumes. */
    public void preload() {
        while (!preloadStep()) { }
    }

    private int preloadProgram;
    private boolean preloadStarted, preloadFinished;
    private boolean preloadTargets;
    private final java.util.ArrayDeque<Runnable> preloadWork = new java.util.ArrayDeque<>();
    private int preloadWorkDone, preloadWorkTotal, effectWorkDone, effectWorkTotal;
    private float reportedPreloadProgress;
    public float preloadProgress() {
        float value = !preloadStarted ? 0 : compute != null && !compute.programsPrepared()
            ? .05f + .10f * compute.programProgress() : preloadProgram <= programs.size()
            ? .15f + .15f * preloadProgram / Math.max(1, programs.size() + 1)
            : !preloadTargets ? .30f + .20f * preloadWorkDone / Math.max(1, preloadWorkTotal)
            : .55f + .44f * effectWorkDone / Math.max(1, effectWorkTotal);
        reportedPreloadProgress = Math.max(reportedPreloadProgress, preloadFinished ? 1 : value);
        return reportedPreloadProgress;
    }
    public String preloadPhase() {
        if (compute != null && !compute.programsPrepared()) return "Compiling compute shaders";
        return !preloadStarted ? "Allocating shader resources" : preloadProgram <= programs.size() ? "Compiling shaders" : "Preparing geometry and textures";
    }
    /** One render-thread batch; returning between batches keeps cancellation and GUI rendering live. */
    public boolean preloadStep() {
        RenderSystem.assertOnRenderThread();
        if (preloadFinished) return true;
        if (!preloadStarted) {
            initializeGraph(true); preloadStarted = true;
            if (pack.terrain() != null) for (var pipeline : net.minecraft.client.renderer.RenderPipelines.requiredPipelines()) {
                if (org.enyo.lumen.client.render.PipelineShaders.vertexPath(pipeline).equals("core/terrain")&&!org.enyo.lumen.client.render.PipelineShaders.orderIndependent(pipeline))
                    preloadWork.add(() -> { terrainPipeline(pipeline); if (shadows != null) shadows.prepareTerrain(pipeline); });
            }
            if (horizons != null) preloadWork.add(horizons::compile);
            preloadWorkTotal = preloadWork.size();
            // GLSL compiles on the worker pool while the render thread links earlier programs.
            programs.stream().filter(java.util.Objects::nonNull).forEach(ShaderProgram::prewarm);
            present.prewarm();
            return false;
        }
        if (compute != null && !compute.programsPrepared()) { compute.prepareProgramStep(); return false; }
        if (preloadProgram < programs.size()) {
            // Joins this program's background compile if it is still running.
            var program = programs.get(preloadProgram++);
            if (program != null) program.compile();
            return false;
        }
        if (preloadProgram == programs.size()) {
            present.compile();
            compilation.compiled();
            if (textures.size() != pack.textures().size()) uploadTextures();
            preloadProgram++;
            return false;
        }
        if (!preloadWork.isEmpty()) { preloadWork.removeFirst().run(); preloadWorkDone++; return false; }
        if (!preloadTargets) {
            var scene = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
            if (scene.width > 0 && scene.height > 0) allocateTargets(scene.width, scene.height);
            var mipFormats = new java.util.HashSet<GpuFormat>();
            for (var target : targets.values()) if (target.mipLevels > 1 && mipFormats.add(target.current().texture.getFormat())) {
                var format = target.current().texture.getFormat();
                preloadWork.add(() -> mipProgram(format,false).compile());
                preloadWork.add(() -> mipProgram(format,true).compile());
            }
            if (pack.legacy() != null) preloadWork.add(this::prepareLegacyDepthPrograms);
            if (shadows != null) { shadows.prepare(FrameContext.empty()); shadows.context = null; }
            preloadTargets = true;
            return false;
        }
        framePrepared = true; // Pipeline factories do not require frame attachments.
        try {
            warmEffects();
            if (materials != null) materials.beginFrame();
            preloadFinished = (pack.legacy() == null || effectsWarmed) && (materials == null || materials.preparationComplete());
            // Selection can run in a readback callback during submission. Let the
            // normal frame submit flush uploads; submitting here would be reentrant.
        } finally {
            framePrepared = false;
        }
        return preloadFinished;
    }

    public void resetHistory() { resetRequested = true; }
    /** Keep GPU resources warm without retaining the departed world's chunks and entities. */
    public void suspendWorld() {
        framePrepared = false;
        preparedContext = null;
        setupWorld = null;
        setupInitialized = false;
        resetHistory();
        uniforms.releaseWorld();
        if (shadows != null) shadows.releaseWorld();
        if (compute != null) compute.releaseWorld();
        if (distant != null) distant.releaseWorld();
    }
    public void preloadTerrainPipelines(List<com.mojang.renderpearl.api.pipeline.RenderPipeline> pipelines) {
        if (pack.terrain() == null) return;
        for (var pipeline : pipelines) {
            terrainPipeline(pipeline);
            if (shadows != null) shadows.prepareTerrain(pipeline);
        }
    }
    /** Render-thread diagnostic access; handles belong to this renderer and expire on resize/reload. */
    public GpuTexture targetTexture(String name) { return targets.get(name).current().texture; }
    public com.mojang.renderpearl.api.buffers.GpuBuffer originalStorageBuffer(int binding){return compute==null?null:compute.storageBuffer(binding);}
    public PbrTextures materials() { return materials; }
    public LegacyMaterialMap legacyMaterialIds(){return legacyMaterialIds;}
    public GpuTexture translucentDepthTexture(int layer) { return surfaceDepth(layer).texture; }
    public GpuTexture snapshotTexture(String name) { return snapshots.get(name).texture; }
    public GpuTexture originalDepthTexture(String name){return legacyDepthViews.get(name).texture;}
    public int terrainPipelineCount() { return terrainPrograms.size(); }
    public int geometryPipelineCount(GeometryStage stage) { return geometryPrograms.getOrDefault(stage, Map.of()).size(); }
    public int distantTriangleCount(){return distant==null?0:distant.triangleCount;}
    public int distantRetainedChunks(){return distant==null?0:distant.retainedChunks;}
    public long distantVertexUploads(){return distant==null?0:distant.vertexUploads();}
    public long distantCacheScans(){return distant==null?0:distant.cacheScans();}
    public float nativeFarPlane(){return preparedContext==null?0:preparedContext.farPlane();}
    /** Called for every submitted draw, so the answer is precomputed per stage. */
    public boolean geometryEnabled(GeometryStage stage) { return enabledGeometry.contains(stage); }
    private boolean computeGeometryEnabled(GeometryStage stage) {
        if(pack.geometry().containsKey(stage.key))return true;
        if(stage==GeometryStage.ENTITY||stage==GeometryStage.BLOCK_ENTITY||stage==GeometryStage.HAND)
            return java.util.stream.Stream.of(GeometryStage.GLINT,GeometryStage.DAMAGED_BLOCK,GeometryStage.EYES,GeometryStage.BEACON,GeometryStage.LIGHTNING,
                    stage==GeometryStage.ENTITY?GeometryStage.ENTITY_TRANSLUCENT:stage==GeometryStage.HAND?GeometryStage.HAND_TRANSLUCENT:GeometryStage.BLOCK_ENTITY_TRANSLUCENT)
                .anyMatch(value->pack.geometry().containsKey(value.key));
        return false;
    }
    public void prepareMaterialTexture(net.minecraft.resources.Identifier id, net.minecraft.client.renderer.texture.AbstractTexture texture) {
        if(materials != null && framePrepared){if(pack.legacy()!=null)materials.request(id,texture);else materials.prepare(id,texture);}
    }
    public ShadowRenderer shadows() { return shadows; }
    void registerShadowPipeline(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline){if(compute!=null)compute.register(pipeline);}
    /** Uniform uploads for the shadow caster pass; 26.3 requires them before the pass opens. */
    void prepareShadowCaster(){uniforms.updatePass(pack.shadow().resolution(),pack.shadow().resolution(),-10);}
    void bindShadowCaster(com.mojang.renderpearl.api.commands.RenderPass pass) {
        uniforms.bind(pass);
        if(materials!=null)TerrainPassHooks.registerMaterials(pass,materials);
        bindLegacyDefaults(pass);
    }
    void shadowMips(List<NamedTarget> colors){for(var color:colors)color.invalidateMips();}
    public ComputeGraph compute() { return compute; }
    public boolean translucentEnabled() { return framePrepared&&pack.translucent()!=null; }
    public boolean translucentSurfaceEnabled() { return translucentEnabled()&&pack.translucent().surface()!=null; }
    public GpuTexture translucentDepthTexture() { return translucentDepth==null?null:translucentDepth.texture; }
    public void renderShadows() { if (shadows != null && framePrepared && !shadows.rendered()) {shadows.render();var scene=net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();for(int i:stage("shadow"))executePass(i,scene);} }
    public org.joml.Vector2f jitter() { return pack.temporalJitter() ? TemporalJitter.sample(uniforms.frameIndex()) : new org.joml.Vector2f(); }

    public void captureOpaque(RenderTarget scene) {
        if(!framePrepared&&pack.legacy()!=null)return;
        WorldRenderPass.suspend(); // 26.3 is still inside its shared world pass here; copies and Lumen passes need it closed.
        if(boatMasksEnabled())BoatWaterMask.upload(compute);
        if(distant!=null&&framePrepared)distant.draw(scene,preparedContext,uniforms,targets);
        invalidateFrozenInputs(); // Translucent draws see the finished opaque buffers.
        capture("OpaqueColor", scene.getColorTexture());capture("OpaqueDepth", scene.getDepthTexture());
        if(translucentDepth!=null)RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(scene.getDepthTexture(),translucentDepth.texture,0,0,0,0,0,scene.width,scene.height);
        for(var depth:peeledDepths)RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(scene.getDepthTexture(),depth.texture,0,0,0,0,0,scene.width,scene.height);
        if(framePrepared&&!executedStages.contains("deferred")&&stagePasses.containsKey("deferred")){
            if(pack.terrain()!=null)pack.terrain().outputs().forEach(output->invalidateMips(targets.get(output)));
            geometryOutputs.forEach(output->invalidateMips(targets.get(output)));
            executeStage("deferred",scene);
        }
    }
    /** True while this frame's LODs belong to the pack's dh_* programs instead of DH's own renderer. */
    public boolean distantHorizonsActive(){return horizons!=null&&framePrepared;}
    private long distantHorizonsBuffers;
    /** LOD buffers drawn by the pack so far; diagnostic. */
    public long distantHorizonsBuffers(){return distantHorizonsBuffers;}
    /**
     * Distant Horizons calls this where Iris binds its DH framebuffers: before opaque chunks, then before
     * translucent chunks. LODs fill the gbuffers against their own depth; packs merge them using dhDepthTex.
     */
    public void drawDistantHorizons(List<DistantHorizonsDraw> draws,boolean translucent){
        if(!distantHorizonsActive())return;
        var scene=net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if(scene.width!=sceneWidth||scene.height!=sceneHeight||scene.getColorTextureView()==null)return;
        var program=horizons.program(translucent);program.compile();
        if(!draws.isEmpty()){
            flushMips(program.name);
            horizons.uploadOrigins(draws);
            uniforms.updatePass(sceneWidth,sceneHeight,-1-GeometryStage.DISTANT.id);
            var descriptor=RenderPassDescriptor.builder(()->"Lumen Distant Horizons "+program.name).withDepthAttachment(horizons.depthView(),java.util.OptionalDouble.empty())
                .withRenderArea(new RenderPass.RenderArea(0,0,sceneWidth,sceneHeight));
            if(program.sceneOutput)descriptor.withColorAttachment(scene.getColorTextureView(),Optional.empty());
            for(String output:program.outputs)descriptor.withColorAttachment(targets.get(output).current().mips.getFirst());
            var feedback=freezeLegacyInputs(program.outputs);
            var pass=LegacyRenderArea.create(RenderSystem.getDevice().createCommandEncoder(),descriptor);
            try(pass){
                legacyFeedback.put(pass,feedback);
                uniforms.bind(pass);bindLegacyDefaults(pass);
                if(materials!=null)TerrainPassHooks.registerMaterials(pass,materials);
                if(shadows!=null){shadows.bind(pass);shadows.bindTextures(pass);}
                pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(program.pipeline));bindLegacyInputs(pass,program.name);
                horizons.draw(pass,draws);distantHorizonsBuffers+=draws.size();
            }finally{legacyFeedback.remove(pass);}
            for(String output:program.outputs)invalidateMips(targets.get(output));
        }
        // dhDepthTex1 holds the LODs before water; dhDepthTex0 is refreshed after each LOD pass.
        if(!translucent){convertLegacyDepth("DistantOpaqueDepth",horizons.depthView());captured.add("DistantOpaqueDepth");}
        convertLegacyDepth("DistantDepth",horizons.depthView());captured.add("DistantDepth");
    }
    public boolean boatMasksEnabled(){return compute!=null&&pack.images().containsKey(BoatWaterMask.IMAGE);}
    private FrameContext preparedContext;
    public void captureWorld(RenderTarget scene) {
        if(!framePrepared&&pack.legacy()!=null)return;
        invalidateFrozenInputs(); // Hand draws see the finished world buffers.
        capture("WorldColor",scene.getColorTexture());capture("WorldDepth",scene.getDepthTexture());
        if(preparedContext!=null)uniforms.captureDepth(scene.getDepthTexture(),preparedContext);
    }
    /** Freeze native first-person color before screen effects and postprocessing. */
    public void captureHand(RenderTarget scene) { if(framePrepared){capture("HandColor",scene.getColorTexture());if(pack.legacy()!=null&&captured.contains("WorldDepth"))mergeLegacyDepth(scene);} }
    private void mergeLegacyDepth(RenderTarget scene){
        var device=RenderSystem.getDevice();
        if(legacyDepth==null||legacyDepth.texture.getWidth(0)!=scene.width||legacyDepth.texture.getHeight(0)!=scene.height){
            if(legacyDepth!=null)legacyDepth.close();legacyDepth=new StaticTexture(resources.texture("depth/original",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_SRC,GpuFormat.R32_FLOAT,scene.width,scene.height,1),true);legacyDepth.view=device.createTextureView(legacyDepth.texture);
        }
        prepareLegacyDepthPrograms();
        var converted=legacyDepthTarget("LegacyDepth",scene.width,scene.height);
        try(var pass=device.createCommandEncoder().createRenderPass(RenderPassDescriptor.builder(()->"Lumen merge and convert original hand depth")
                .withColorAttachment(legacyDepth.view).withColorAttachment(converted.view).build())){
            pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(legacyDepthProgram.pipeline));var sampler=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            pass.setUniform("WorldDepth",snapshots.get("WorldDepth").view,sampler);pass.setUniform("HandDepth",scene.getDepthTextureView(),sampler);pass.draw(3,1,0,0);
        }captured.add("LegacyDepth");
    }
    private void prepareLegacyDepthPrograms(){
        if(legacyDepthProgram==null)legacyDepthProgram=new ShaderProgram(generation+"/legacy_depth",ShaderProgram.FULLSCREEN_VERTEX,"""
            #version 450
            uniform sampler2D WorldDepth;uniform sampler2D HandDepth;
            layout(location=0) out float depth;layout(location=1) out float legacy;
            void main(){ivec2 p=ivec2(gl_FragCoord.xy);float hand=texelFetch(HandDepth,p,0).r;depth=hand>0?hand:texelFetch(WorldDepth,p,0).r;legacy=1.0-depth;}
            """,List.of("WorldDepth","HandDepth"),List.of(GpuFormat.R32_FLOAT,GpuFormat.R32_FLOAT),false);
        legacyDepthProgram.compile();
        prepareLegacyDepthConversion();
    }

    private StaticTexture legacyDepthTarget(String name,int width,int height){
        var target=legacyDepthViews.get(name);var device=RenderSystem.getDevice();
        if(target==null||target.texture.getWidth(0)!=width||target.texture.getHeight(0)!=height){
            if(target!=null)target.close();
            target=new StaticTexture(resources.texture("depth/gl/"+name,GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_SRC,GpuFormat.R32_FLOAT,width,height,1),true);
            target.view=device.createTextureView(target.texture);legacyDepthViews.put(name,target);
        }return target;
    }
    private void convertLegacyDepth(String name,GpuTextureView source){
        var texture=source.texture();var target=legacyDepthTarget(name,texture.getWidth(0),texture.getHeight(0));
        prepareLegacyDepthConversion();
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Lumen convert original depth",target.view,Optional.empty())){
            pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(legacyDepthConversion.pipeline));pass.setUniform("Source",source,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));pass.draw(3,1,0,0);
        }
    }
    private void prepareLegacyDepthConversion(){
        if(legacyDepthConversion==null)legacyDepthConversion=new ShaderProgram(generation+"/gl_depth",ShaderProgram.FULLSCREEN_VERTEX,"""
            #version 450
            uniform sampler2D Source;layout(location=0) out float depth;
            void main(){depth=1.0-texelFetch(Source,ivec2(gl_FragCoord.xy),0).r;}
            """,List.of("Source"),List.of(GpuFormat.R32_FLOAT),false);
        legacyDepthConversion.compile();
    }
    private GpuTextureView legacyDepthInput(String source,RenderTarget scene){
        String name=source.equals("SceneDepth")?(captured.contains("LegacyDepth")?"LegacyDepth":"WorldDepth"):source;
        if(!captured.contains(name))name=captured.contains("OpaqueDepth")?"OpaqueDepth":preparedContext.worldIdentity()==null&&captured.contains("LegacyDepth")?"LegacyDepth":"Empty";
        return legacyDepthTarget(name,scene.width,scene.height).view;
    }
    private static boolean originalDepthSampler(String name,String source){return name.length()==9&&name.startsWith("depthtex")&&name.charAt(8)>='0'&&name.charAt(8)<='2'&&SCENE_DEPTHS.contains(source);}

    private void capture(String name, GpuTexture source) {
        if (!snapshotSources.contains(name)) return;
        if (source == null) throw new IllegalStateException("Missing scene texture for " + name);
        if (pack.legacy() != null && name.equals("OpaqueDepth") && !opaqueSnapshotNeeded) {
            // Nothing samples the raw copy; convert straight from the live scene depth instead.
            var scene = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
            if (scene.getDepthTexture() == source && scene.getDepthTextureView() != null) {
                captured.add(name);
                convertLegacyDepth(name, scene.getDepthTextureView());
                return;
            }
        }
        var copy = snapshots.get(name);
        if (copy == null || copy.texture.getWidth(0) != source.getWidth(0) || copy.texture.getHeight(0) != source.getHeight(0) || copy.texture.getFormat() != source.getFormat()) {
            if (copy != null) copy.close();
            var device = RenderSystem.getDevice();
            copy = new StaticTexture(resources.texture("snapshot/"+name, GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    source.getFormat(), source.getWidth(0), source.getHeight(0), 1),true);
            snapshots.put(name, copy);
            copy.view = device.createTextureView(copy.texture);
        }
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(source, copy.texture, 0, 0, 0, 0, 0, source.getWidth(0), source.getHeight(0));
        captured.add(name);
        if(pack.legacy()!=null&&(name.equals("OpaqueDepth")||name.equals("WorldDepth")))convertLegacyDepth(name,copy.view);
    }
    public void render(RenderTarget scene) { render(scene, FrameContext.empty()); }

    public void prepareFrame(RenderTarget scene, FrameContext context) {
        preparedContext=context;
        compile(); // Reinstates custom sources if a resource reload clears the game's shared cache.
        if (scene.width <= 0 || scene.height <= 0) return;
        boolean resized = sceneWidth != scene.width || sceneHeight != scene.height;
        if (resized) allocateTargets(scene.width, scene.height);
        if (resized && compute != null) compute.resizeImages(scene.width, scene.height);
        if(compute!=null)compute.inputs(scene.width,scene.height,(source,sampled)->!sampled?storageInput(source,scene):pack.legacy()!=null&&SCENE_DEPTHS.contains(source)?legacyDepthInput(source,scene):input(source,scene),this::computeInputSampler);
        if (textures.size() != pack.textures().size()) uploadTextures();
        if(pack.legacy()!=null){
            if(shadows==null)emptyLegacyShadow();
            ensureLegacyWhite();var empty=legacyDepthTarget("Empty",scene.width,scene.height);
            // Nothing renders into the empty depth target, so one clear per allocation is enough.
            if(emptyDepthCleared!=empty.texture){
                try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Lumen clear original depth",empty.view,Optional.of(new org.joml.Vector4f(1)))){}
                emptyDepthCleared=empty.texture;
            }
        }
        if (materials != null) materials.beginFrame();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        boolean reset=!historyValid || resized || resetRequested || uniforms.discontinuity(context);
        if(legacyFogClear&&targets.containsKey("colortex0"))targets.get("colortex0").frameClear(new org.joml.Vector4f(context.fogColor().x,context.fogColor().y,context.fogColor().z,1));
        if (reset) {
            targets.values().forEach(target -> target.reset(encoder));
            historyValid = false;
            resetRequested = false;
        }
        boolean clearNext=pack.legacy()==null;
        if(!reset)targets.values().forEach(target -> target.beginFrame(encoder,clearNext));
        invalidateFrozenInputs();
        if(translucentDepth!=null)encoder.clearDepthTexture(translucentDepth.texture,0.0);
        peeledDepths.forEach(depth->encoder.clearDepthTexture(depth.texture,0.0));
        if(horizons!=null)horizons.beginFrame(scene.width,scene.height);
        uniforms.update(context, scene.width, scene.height, historyValid);
        if (shadows != null) {shadows.prepare(context);if(reset)shadows.resetHistory(encoder);}
        uniforms.updateLegacy(context,shadows==null?null:shadows.camera);
        if(compute!=null) {
            compute.shadowUniform(shadows==null?null:shadows.uniformBuffer());
            uniforms.updatePass(scene.width,scene.height,-2);
            compute.beginFrame(context,reset,uniforms);
        }
        framePrepared = true;
        warmEffects();
        if(pack.legacy()!=null&&context.worldIdentity()!=null&&!preparationComplete()){
            org.enyo.lumen.client.LumenClient.LOGGER.info("Lumen preparing {} before presenting the shader frame",pack.name());
            long started=System.nanoTime();int batches=0;
            // Hold the last presented frame instead of showing unshaded gameplay.
            // Submit bounded batches so staging uploads do not accumulate for the
            // entire loading period. Temporal inputs and compute advance only once.
            while(!preparationComplete()){
                if(materials!=null)materials.beginFrame();
                if(compute!=null)compute.prepareMaterials(context);
                warmEffects();
                if(++batches%16==0)RenderSystem.getDevice().createCommandEncoder().submit();
            }
            RenderSystem.getDevice().createCommandEncoder().submit();
            org.enyo.lumen.client.LumenClient.LOGGER.info("Lumen preparation complete for {} in {} ms",pack.name(),(System.nanoTime()-started)/1_000_000);
            var binaries=ShaderBinaryCache.runtime();
            org.enyo.lumen.client.LumenClient.LOGGER.info("Lumen shader binary cache: {} reused, {} compiled this session ({} on {} worker threads)",binaries.hits(),binaries.misses(),binaries.prewarmed(),ShaderBinaryCache.workers());
            org.enyo.lumen.client.LumenClient.LOGGER.info("Lumen equivalent native pipelines reused: {}",NativePipelines.reuseHits());
        }
        executedStages.clear();
        if(!preparationComplete()){framePrepared=false;return;}
        if(!setupInitialized||setupWorld!=context.worldIdentity()||resized){executeStage("setup",scene);setupInitialized=true;setupWorld=context.worldIdentity();}
        executeStage("begin",scene);
        executeStage("prepare",scene);
    }
    private boolean setupInitialized;
    private Object setupWorld;
    private boolean effectsWarmed;
    /** Queued effect preparation; prewarm starts its GLSL compiles on the worker pool before run() needs them. */
    private interface Preparation extends Runnable { default void prewarm(){} }
    private final java.util.ArrayDeque<Preparation> effectPreparation=new java.util.ArrayDeque<>();
    private final java.util.Set<Preparation> effectPrewarmed=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private Preparation geometryStep(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,GeometryStage stage){
        return new Preparation(){
            public void run(){geometryPipeline(pipeline,stage);}
            public void prewarm(){var program=geometryProgram(pipeline,stage);if(program!=null)program.prewarm();}
        };
    }
    private Preparation shadowStep(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,GeometryStage stage){
        return new Preparation(){
            public void run(){shadows.geometryPipeline(pipeline,stage,-1);}
            public void prewarm(){shadows.prewarmGeometry(pipeline,stage);}
        };
    }
    private boolean effectsQueued;
    public boolean preparationComplete(){return (pack.legacy()==null||effectsWarmed)&&(compute==null||compute.materialsReady())&&(materials==null||materials.preparationComplete());}
    private void warmEffects(){
        if((effectsWarmed&&effectPreparation.isEmpty())||pack.legacy()==null)return;
        if(!effectsQueued){effectsQueued=true;
        effectPreparation.add(()->drawMaterials.prepareAll(legacyMaterialIds().renderedIds()));
        for(var pipeline:net.minecraft.client.renderer.RenderPipelines.requiredPipelines()){
            String vertex=org.enyo.lumen.client.render.PipelineShaders.vertexPath(pipeline);GeometryStage stage=null;
            if(pipeline.getShaderDefines().flags().contains("IS_GUI")||PipelineShaders.orderIndependent(pipeline))continue;
            if(vertex.equals("core/particle"))stage=pipeline.getLocation().getPath().contains("weather")?GeometryStage.WEATHER:GeometryStage.PARTICLE;
            else if(vertex.equals("core/glint"))stage=GeometryStage.GLINT;
            else if(vertex.equals("core/item"))stage=GeometryStage.ENTITY;
            else if(vertex.equals("core/sky")||vertex.equals("core/stars"))stage=GeometryStage.SKY_BASIC;
            else if(vertex.equals("core/clouds"))stage=GeometryStage.CLOUD;
            else if(vertex.equals("core/rendertype_beacon_beam"))stage=GeometryStage.BEACON;
            else if(vertex.equals("core/rendertype_lightning"))stage=GeometryStage.LIGHTNING;
            else if(vertex.equals("core/rendertype_lines"))stage=GeometryStage.LINE;
            else if(vertex.equals("core/rendertype_crumbling"))stage=GeometryStage.DAMAGED_BLOCK;
            else if(vertex.equals("core/position_tex")&&pipeline.getLocation().getPath().contains("celestial"))stage=GeometryStage.SKY_TEXTURED;
            else if(pipeline.getLocation().getPath().contains("end_sky")||pipeline.getLocation().getPath().contains("end_flash"))stage=GeometryStage.SKY_TEXTURED;
            else if(pipeline.getLocation().getPath().contains("sunrise_sunset"))stage=GeometryStage.SKY_BASIC;
            if(stage!=null&&pack.geometry().containsKey(stage.key)){
                var selected=stage;effectPreparation.add(geometryStep(pipeline,selected));
                if(stage==GeometryStage.PARTICLE&&pack.geometry().containsKey(GeometryStage.PARTICLE_TRANSLUCENT.key))effectPreparation.add(geometryStep(pipeline,GeometryStage.PARTICLE_TRANSLUCENT));
                if(vertex.equals("core/item")&&shadows!=null)effectPreparation.add(shadowStep(pipeline,GeometryStage.ENTITY));
            }
            if(Set.of("core/entity","core/item","core/text","core/block","core/position_tex_color","core/position_color","core/leash").contains(vertex)){
                for(var geometryStage:List.of(GeometryStage.ENTITY,GeometryStage.BLOCK_ENTITY,GeometryStage.HAND)){
                    // Fonts and leash meshes are world features; held signs render their item mesh.
                    // Item meshes are entities or hands, never the block-entity model layout.
                    if(geometryStage==GeometryStage.HAND&&!Set.of("core/entity","core/item","core/block").contains(vertex))continue;
                    if(geometryStage==GeometryStage.BLOCK_ENTITY&&(vertex.equals("core/item")||vertex.equals("core/leash")))continue;
                    if(pack.geometry().containsKey(geometryStage.key))effectPreparation.add(geometryStep(pipeline,geometryStage));
                    if(shadows!=null&&geometryStage!=GeometryStage.HAND)effectPreparation.add(shadowStep(pipeline,geometryStage));
                }
            }
        }
        effectWorkTotal = effectPreparation.size();
        }
        // Work is batched internally; initial world preparation drains these
        // batches before presenting the first shader frame.
        long deadline=System.nanoTime()+4_000_000;int compiled=0;
        // Like Iris, keep the compile pool busy: start the next few items' compiles while the head links.
        int ahead=0,started=0;
        for(var step:effectPreparation){
            if(ahead++>=2*ShaderBinaryCache.workers()||started>=4)break;
            if(effectPrewarmed.add(step)){step.prewarm();started++;}
        }
        // run() joins the head's background compile when it is still in flight.
        while(!effectPreparation.isEmpty()&&compiled<2&&(compiled==0||System.nanoTime()<deadline)){
            var step=effectPreparation.removeFirst();effectPrewarmed.remove(step);step.run();compiled++;effectWorkDone++;
        }
        effectsWarmed=effectPreparation.isEmpty();
    }
    private final java.util.Set<String> executedStages=new java.util.HashSet<>();
    private void executeStage(String stage,RenderTarget scene){
        if(!executedStages.add(stage))return;
        for(int i:stage(stage))executePass(i,scene);
    }

    /** A world frame is prepared: Minecraft's world passes route through {@link WorldRenderPass}. */
    public boolean worldFrameActive(){return framePrepared;}
    public boolean terrainEnabled(){return pack.terrain()!=null;}
    public boolean terrainReplaces(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline){return pack.terrain()!=null&&TerrainProgram.replaces(pack,pipeline);}
    /** The geometry stage of one of this renderer's geometry programs, or null. */
    public GeometryStage geometryStageOf(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline){var program=geometryPipelines.get(pipeline);return program==null?null:program.stage;}
    /** Sky, particle, cloud and weather draws, identified by pipeline now that 26.3 shares their passes. */
    public GeometryStage specialStage(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline){
        String vertex=PipelineShaders.vertexPath(pipeline),name=pipeline.getLocation().getPath();GeometryStage stage=null;
        var target=PipelineShaders.colorTarget(pipeline);boolean blended=target!=null&&target.blendFunction().isPresent();
        if(vertex.equals("core/particle"))stage=name.contains("weather")?GeometryStage.WEATHER:pack.legacy()!=null&&blended&&pack.geometry().containsKey(GeometryStage.PARTICLE_TRANSLUCENT.key)?GeometryStage.PARTICLE_TRANSLUCENT:GeometryStage.PARTICLE;
        else if(vertex.equals("core/clouds"))stage=GeometryStage.CLOUD;
        else if(name.contains("weather"))stage=GeometryStage.WEATHER;
        else if(pack.legacy()!=null){
            if(vertex.equals("core/sky")||vertex.equals("core/stars")||name.contains("sunrise_sunset"))stage=GeometryStage.SKY_BASIC;
            else if(vertex.equals("core/position_tex")&&name.contains("celestial")||name.contains("end_sky")||name.contains("end_flash"))stage=GeometryStage.SKY_TEXTURED;
        }
        return stage!=null&&pack.geometry().containsKey(stage.key)?stage:null;
    }
    public com.mojang.renderpearl.api.commands.RenderPass terrainPass(com.mojang.renderpearl.api.commands.CommandEncoder encoder,
            java.util.function.Supplier<String> label, GpuTextureView color, Optional<org.joml.Vector4fc> clearColor,
            GpuTextureView depth, java.util.OptionalDouble clearDepth) {
        if (pack.terrain() == null || !framePrepared) return null;
        if (color.getWidth(0) != sceneWidth || color.getHeight(0) != sceneHeight || depth == null) {
            throw new IllegalStateException("Terrain pass dimensions/depth do not match prepared world frame.");
        }
        boolean translucent=TranslucentHooks.active()&&pack.translucent()!=null;
        boolean surface=translucent&&TranslucentHooks.surface();
        if(translucent&&!(captured.contains("OpaqueColor")&&captured.contains("OpaqueDepth")))throw new IllegalStateException("Opaque inputs must be captured before translucent draws.");
        flushMips(TranslucentHooks.translucentGroup()?"terrain:translucent":"terrain:opaque");
        var descriptor = RenderPassDescriptor.builder(label)
                .withDepthAttachment(surface?surfaceDepth(TranslucentHooks.layer()).view:depth,surface?java.util.OptionalDouble.empty():clearDepth)
                .withRenderArea(new com.mojang.renderpearl.api.commands.RenderPass.RenderArea(0, 0, sceneWidth, sceneHeight));
        var outputs=translucent?(surface?pack.translucent().surface().outputs():pack.translucent().accumulation().outputs()):pack.terrain().outputs();
        if(pack.legacy()!=null)try{outputs=org.enyo.lumen.client.pack.LegacyDrawPrograms.terrainOutputs(pack.legacy(),TranslucentHooks.translucentGroup());}
        catch(java.io.IOException e){throw new IllegalArgumentException(e);}
        if(pack.legacy()==null||outputs.size()<8)descriptor.withColorAttachment(color,clearColor);
        for (String output : outputs) descriptor.withColorAttachment(targets.get(surface?surfaceTarget(output,TranslucentHooks.layer()):output).current().mips.getFirst());
        var feedback=freezeLegacyInputs(outputs);
        // 26.3 forbids buffer uploads inside a render pass.
        uniforms.updatePass(sceneWidth, sceneHeight, -1);
        var pass = pack.legacy()==null?encoder.createRenderPass(descriptor.build()):LegacyRenderArea.create(encoder,descriptor);legacyFeedback.put(pass,feedback);
        TerrainPassHooks.register(pass, this);
        if (materials != null) TerrainPassHooks.registerMaterials(pass,materials);
        uniforms.bind(pass);
        bindLegacyDefaults(pass);
        if(translucent) {
            pass.setUniform("LumenOpaqueColor",snapshots.get("OpaqueColor").view,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("LumenOpaqueDepth",snapshots.get("OpaqueDepth").view,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            if(surface)pass.setUniform("LumenPreviousTranslucentDepth",TranslucentHooks.layer()==0?snapshots.get("OpaqueDepth").view:surfaceDepth(TranslucentHooks.layer()-1).view,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        }
        if (shadows != null) {
            shadows.bind(pass);
            shadows.bindTextures(pass);
        }
        return pass;
    }

    public com.mojang.renderpearl.api.pipeline.RenderPipeline geometryPipeline(com.mojang.renderpearl.api.pipeline.RenderPipeline original, GeometryStage stage) {
        return geometryPipeline(original,stage,-1);
    }
    public com.mojang.renderpearl.api.pipeline.RenderPipeline geometryPipeline(com.mojang.renderpearl.api.pipeline.RenderPipeline original,GeometryStage stage,int materialId){
        var program=geometryProgram(original,stage);
        if(program==null)return original;
        program.compile(); // Cheap when current; recompiles after the device's shader cache is cleared.
        return program.pipeline;
    }
    /** The glint replay for a 26.3 draw whose native pipeline folds glint in, or null when the pack has no glint stage. */
    public com.mojang.renderpearl.api.pipeline.RenderPipeline fusedGlintPipeline(com.mojang.renderpearl.api.pipeline.RenderPipeline original){
        if(pack.legacy()!=null||!GeometryProgram.fusedGlint(original))return null;
        var program=geometryProgram(original,GeometryStage.GLINT);
        if(program==null||program.stage!=GeometryStage.GLINT)return null;
        program.compile();return program.pipeline;
    }
    /** The program {@link #geometryPipeline} would use, or null when the original renders unchanged. */
    private GeometryProgram geometryProgram(com.mojang.renderpearl.api.pipeline.RenderPipeline original,GeometryStage stage){
        stage=geometryStage(original,stage);
        if (!framePrepared || !pack.geometry().containsKey(stage.key) || !GeometryProgram.supported(original)) return null;
        var cache = geometryPrograms.computeIfAbsent(stage, ignored -> new java.util.HashMap<>());
        final var selected=stage;
        var key=new GeometryKey(original,pack.legacy()==null?-1:LegacyDrawInputs.DYNAMIC);
        return cache.computeIfAbsent(key, value -> {
            var created=new GeometryProgram(generation, cache.size(), value.pipeline(), selected, pack,value.materialId());
            if(compute!=null)compute.register(created.pipeline);
            geometryPipelines.put(created.pipeline, created);
            return created;
        });
    }
    private GeometryStage geometryStage(com.mojang.renderpearl.api.pipeline.RenderPipeline original,GeometryStage fallback){
        String vertex=org.enyo.lumen.client.render.PipelineShaders.vertexPath(original),name=original.getLocation().getPath();GeometryStage candidate=null;
        if(vertex.equals("core/glint"))candidate=GeometryStage.GLINT;
        else if(pack.legacy()!=null&&vertex.equals("core/rendertype_lines"))candidate=GeometryStage.LINE;
        else if(pack.legacy()!=null&&vertex.equals("core/item")&&fallback==GeometryStage.ENTITY)candidate=GeometryStage.ITEM;
        else if(pack.legacy()!=null&&name.contains("emissive")&&(fallback==GeometryStage.ENTITY||fallback==GeometryStage.ENTITY_TRANSLUCENT))candidate=GeometryStage.ENTITY_GLOWING;
        else if(vertex.equals("core/rendertype_crumbling"))candidate=GeometryStage.DAMAGED_BLOCK;
        else if(name.contains("eyes"))candidate=GeometryStage.EYES;
        else if(vertex.equals("core/rendertype_beacon_beam"))candidate=GeometryStage.BEACON;
        else if(vertex.equals("core/rendertype_lightning"))candidate=GeometryStage.LIGHTNING;
        else if(org.enyo.lumen.client.render.PipelineShaders.colorTarget(original).blendFunction().isPresent())candidate=switch(fallback){
            case ENTITY->GeometryStage.ENTITY_TRANSLUCENT;case BLOCK_ENTITY->GeometryStage.BLOCK_ENTITY_TRANSLUCENT;case HAND->GeometryStage.HAND_TRANSLUCENT;default->null;};
        return candidate!=null&&pack.geometry().containsKey(candidate.key)?candidate:fallback;
    }
    public RenderPass specialPass(GeometryStage stage,CommandEncoder encoder,java.util.function.Supplier<String> label,GpuTextureView color,Optional<org.joml.Vector4fc> clear,GpuTextureView depth,java.util.OptionalDouble clearDepth) {
        if(!framePrepared||!pack.geometry().containsKey(stage.key)||depth==null||color.getWidth(0)!=sceneWidth||color.getHeight(0)!=sceneHeight)return null;
        flushMips("special:"+stage.key);
        var descriptor=RenderPassDescriptor.builder(label).withDepthAttachment(depth,clearDepth)
            .withRenderArea(new RenderPass.RenderArea(0,0,sceneWidth,sceneHeight));
        if(pack.legacy()==null||pack.geometry().get(stage.key).outputs().size()<8)descriptor.withColorAttachment(color,clear);
        for(var output:pack.geometry().get(stage.key).outputs())descriptor.withColorAttachment(targets.get(output).current().mips.getFirst());
        var feedback=freezeLegacyInputs(pack.geometry().get(stage.key).outputs());
        uniforms.updatePass(sceneWidth,sceneHeight,-1-stage.id); // Uploads must precede the pass.
        var pass=pack.legacy()==null?encoder.createRenderPass(descriptor.build()):LegacyRenderArea.create(encoder,descriptor);legacyFeedback.put(pass,feedback);TerrainPassHooks.registerSpecial(pass,this,stage);TerrainPassHooks.registerGeometry(pass,this);
        uniforms.bind(pass);
        if(materials!=null)TerrainPassHooks.registerMaterials(pass,materials);
        bindLegacyDefaults(pass);
        if(shadows!=null){shadows.bind(pass);shadows.bindTextures(pass);}return pass;
    }

    public com.mojang.renderpearl.api.commands.RenderPass geometryPass(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline,
            com.mojang.renderpearl.api.commands.CommandEncoder encoder, java.util.function.Supplier<String> label,
            GpuTextureView color, Optional<org.joml.Vector4fc> clearColor, GpuTextureView depth, java.util.OptionalDouble clearDepth) {
        var program = geometryPipelines.get(pipeline);
        if (program == null || !framePrepared) return null;
        if (GEOMETRY_DIAGNOSTICS && geometryObserved.add(program.stage)) org.enyo.lumen.client.LumenClient.LOGGER.info("Geometry draw: {} {} (original={}, outputs={})", program.stage, pipeline,program.legacy==null?"native":program.legacy.name,program.geometry.outputs());
        return stagePass(program.stage, encoder, label, color, clearColor, depth, clearDepth);
    }
    /** A pass with the attachments of one geometry stage; every program of the stage writes the same outputs. */
    public com.mojang.renderpearl.api.commands.RenderPass stagePass(GeometryStage stage,
            com.mojang.renderpearl.api.commands.CommandEncoder encoder, java.util.function.Supplier<String> label,
            GpuTextureView color, Optional<org.joml.Vector4fc> clearColor, GpuTextureView depth, java.util.OptionalDouble clearDepth) {
        var geometry = pack.geometry().get(stage.key);
        if (geometry == null || !framePrepared) return null;
        if (color.getWidth(0) != sceneWidth || color.getHeight(0) != sceneHeight) {
            throw new IllegalStateException("Geometry color attachment dimensions do not match the prepared world frame.");
        }
        flushMips("geometry:"+stage.key);
        var descriptor = RenderPassDescriptor.builder(label)
                .withRenderArea(new com.mojang.renderpearl.api.commands.RenderPass.RenderArea(0, 0, sceneWidth, sceneHeight));
        // See-through geometry deliberately has no depth attachment. Preserve that
        // choice instead of rejecting the pass or attaching the world's depth buffer.
        if (depth != null) {
            if (depth.getWidth(0) != sceneWidth || depth.getHeight(0) != sceneHeight) {
                throw new IllegalStateException("Geometry depth attachment dimensions do not match the prepared world frame.");
            }
            descriptor.withDepthAttachment(depth, clearDepth);
        }
        if(pack.legacy()==null||geometry.outputs().size()<8)descriptor.withColorAttachment(color,clearColor);
        for (String output : geometry.outputs()) descriptor.withColorAttachment(targets.get(output).current().mips.getFirst());
        var feedback=freezeLegacyInputs(geometry.outputs());
        uniforms.updatePass(sceneWidth, sceneHeight, -1 - stage.id); // Uploads must precede the pass.
        var pass = pack.legacy()==null?encoder.createRenderPass(descriptor.build()):LegacyRenderArea.create(encoder,descriptor);legacyFeedback.put(pass,feedback);
        TerrainPassHooks.registerGeometry(pass,this);
        if (materials != null) TerrainPassHooks.registerMaterials(pass,materials);
        uniforms.bind(pass);
        bindLegacyDefaults(pass);
        if (shadows != null) {
            shadows.bind(pass);
            shadows.bindTextures(pass);
        }
        return pass;
    }

    com.mojang.renderpearl.api.pipeline.RenderPipeline terrainPipeline(com.mojang.renderpearl.api.pipeline.RenderPipeline original) {
        var cache=TranslucentHooks.surface()?(TranslucentHooks.layer()==0?surfacePrograms:peeledPrograms.computeIfAbsent(TranslucentHooks.layer(),ignored->new java.util.IdentityHashMap<>())):terrainPrograms;
        var program = cache.computeIfAbsent(original, key -> {
            var created=new TerrainProgram(generation, cache.size(), key, pack);
            if(compute!=null)compute.register(created.pipeline);
            terrainPipelines.put(created.pipeline,created);
            return created;
        });
        program.compile(); // Cheap when current; recompiles after the device's shader cache is cleared.
        return program.pipeline;
    }
    private java.util.Set<String> freezeLegacyInputs(List<String> outputs){
        if(pack.legacy()==null)return java.util.Set.of();
        // Snapshot before the first writer even if a different geometry stage is the
        // eventual reader. Unlike mip demand, feedback ownership is cross-stage.
        var frozen=feedbackSources.computeIfAbsent(outputs,key->{
            var sources=new java.util.HashSet<String>();
            for(String output:key)if(legacyInputSources.contains(output))sources.add(output);
            return Set.copyOf(sources);
        });
        if(frozen.isEmpty())return frozen;
        // Like Iris, gbuffer programs sample a written buffer as it was when the phase began:
        // the copy stays valid until a fullscreen pass, compute dispatch or new frame rewrites
        // the target, instead of being repeated for every entity/block-entity draw pass.
        var encoder=RenderSystem.getDevice().createCommandEncoder();
        for(String name:frozen){
            long written=targetWrites.getOrDefault(name,0L);
            if(Long.valueOf(written).equals(frozenGeneration.get(name)))continue;
            var target=targets.get(name);ensureMips(target);
            for(int mip=0;mip<target.mipLevels;mip++)encoder.copyTextureToTexture(target.current().texture,target.next().texture,mip,0,0,0,0,target.width>>mip,target.height>>mip);
            frozenGeneration.put(name,written);
        }
        return frozen;
    }
    private void targetWritten(String name){targetWrites.put(name,++writeGeneration);}
    private void storageInputWritten(String source){
        var target=targets.get(source);
        if(target!=null){target.invalidateMips();targetWritten(source);frozenGeneration.remove(source);}
        else if(shadows!=null)shadows.colorWritten(source);
    }
    private void invalidateFrozenInputs(){frozenGeneration.clear();}
    void bindLegacyPipeline(RenderPass pass,com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline){
        if(pack.legacy()==null)return;
        var terrain=terrainPipelines.get(pipeline);var geometry=geometryPipelines.get(pipeline);
        var draw=terrain!=null?terrain.legacy:geometry!=null?geometry.legacy:null;if(draw!=null)bindLegacyInputs(pass,draw.name);
    }
    private com.mojang.renderpearl.api.textures.GpuSampler computeInputSampler(NativeShaderPack.Input value){
        if(value.source().endsWith("Compare"))return shadowComparison(value.linear());
        boolean linear=value.linear(),repeat=false;
        if(value.source().startsWith("texture:")){var texture=pack.textures().get(value.source().substring(8));linear=texture.linear();repeat=texture.repeat();}
        return repeat?RenderSystem.getSamplerCache().getRepeat(linear?FilterMode.LINEAR:FilterMode.NEAREST,true):RenderSystem.getSamplerCache().getClampToEdge(linear?FilterMode.LINEAR:FilterMode.NEAREST,true);
    }
    /** Runs on every pipeline change inside gbuffer passes; the binding plan is built once per program. */
    void bindLegacyInputs(RenderPass pass,String program){
        if(pack.legacy()==null)return;
        var plans=legacyStagePlans.computeIfAbsent(program,name->pack.legacy().stageInputs().getOrDefault(name,Map.of()).entrySet().stream()
            .map(entry->InputPlan.of(entry.getKey(),entry.getValue(),pack,false)).toArray(InputPlan[]::new));
        if(plans.length==0)return;
        var scene=net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var feedback=legacyFeedback.getOrDefault(pass,java.util.Set.of());
        for(var plan:plans){
            var view=plan.originalDepth()?legacyDepthInput(plan.source(),scene):
                feedback.contains(plan.source())?targets.get(plan.source()).next().view:input(plan.source(),scene,false);
            pass.setUniform(plan.name(),view,sampler(plan));
        }
    }
    private com.mojang.renderpearl.api.textures.GpuSampler sampler(InputPlan plan){
        if(plan.compare())return shadowComparison(plan.linear());
        var filter=plan.linear()?FilterMode.LINEAR:FilterMode.NEAREST;
        return plan.repeat()?RenderSystem.getSamplerCache().getRepeat(filter,true):RenderSystem.getSamplerCache().getClampToEdge(filter,true);
    }
    private void ensureLegacyWhite(){
        if(legacyWhite==null){var device=RenderSystem.getDevice();legacyWhite=new StaticTexture(resources.texture("constant/white",GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING,GpuFormat.RGBA8_UNORM,1,1,1),true);legacyWhite.view=device.createTextureView(legacyWhite.texture);
            try(var image=new NativeImage(1,1,false)){image.setPixel(0,0,-1);device.createCommandEncoder().writeToTexture(legacyWhite.texture,image);}}
    }
    private com.mojang.renderpearl.api.textures.GpuSampler shadowComparison(boolean linear){
        if(shadows!=null)return shadows.comparisonSampler(linear);
        if(linear){if(legacyCompareLinear==null)legacyCompareLinear=ShadowComparisonSampler.create(true);return legacyCompareLinear;}
        if(legacyCompareNearest==null)legacyCompareNearest=ShadowComparisonSampler.create(false);return legacyCompareNearest;
    }
    private GpuTextureView emptyLegacyShadow(){
        if(legacyShadowEmpty==null){var device=RenderSystem.getDevice();legacyShadowEmpty=new StaticTexture(resources.texture("constant/empty-shadow",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_DST,GpuFormat.D32_FLOAT,1,1,1),true);legacyShadowEmpty.view=device.createTextureView(legacyShadowEmpty.texture);device.createCommandEncoder().clearDepthTexture(legacyShadowEmpty.texture,1);}
        return legacyShadowEmpty.view;
    }
    private void bindLegacyDefaults(RenderPass pass){
        if(pack.legacy()==null)return;
        drawMaterials.bind(pass,-1);
        var nearest=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        // Textured native draws replace these defaults with their real atlas and lightmap.
        pass.setUniform("Sampler0",legacyWhite.view,nearest);pass.setUniform("Sampler2",net.minecraft.client.Minecraft.getInstance().gameRenderer.lightmap(),nearest);
    }
    void closedPass(RenderPass pass){legacyFeedback.remove(pass);}

    public void prepareTerrainPipelines(java.util.List<com.mojang.renderpearl.api.pipeline.RenderPipeline> pipelines) {
        if(pack.terrain()==null)return;
        for(var pipeline:pipelines){
            if(pack.legacy()!=null&&!preparationComplete()){
                if(queuedTerrain.add(pipeline)){effectsWarmed=false;effectPreparation.addFirst(()->{terrainPipeline(pipeline);if(shadows!=null)shadows.prepareTerrain(pipeline);});}
            }else if(framePrepared){terrainPipeline(pipeline);if(shadows!=null)shadows.prepareTerrain(pipeline);}
        }
    }
    private final java.util.Set<com.mojang.renderpearl.api.pipeline.RenderPipeline> queuedTerrain=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    public void render(RenderTarget scene, FrameContext context) {
        if (!framePrepared){if(context.worldIdentity()!=null)return;prepareFrame(scene, context);}
        if(context.worldIdentity()!=null&&preparedContext.worldIdentity()!=context.worldIdentity())return;
        if (scene.width <= 0 || scene.height <= 0) return;
        if (scene.width != sceneWidth || scene.height != sceneHeight) throw new IllegalStateException("Scene resized during terrain frame.");
        compile();
        if(pack.legacy()!=null&&context.worldIdentity()==null&&scene.getDepthTextureView()!=null){convertLegacyDepth("LegacyDepth",scene.getDepthTextureView());captured.add("LegacyDepth");}
        if (shadows != null && !shadows.rendered()) {
            if (context.worldIdentity() != null) throw new IllegalStateException("Shadow caster stage did not execute.");
            shadows.render();
            for(int i:stage("shadow"))executePass(i,scene);
        }
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        // Mip chains are rebuilt lazily, just before something samples them.
        if (pack.terrain() != null) for (String output : pack.terrain().outputs()) invalidateMips(targets.get(output));
        if(pack.translucent()!=null) {
            pack.translucent().accumulation().outputs().forEach(output->invalidateMips(targets.get(output)));
            if(pack.translucent().surface()!=null)for(int layer=0;layer<surfaceLayerCount();layer++)for(String output:pack.translucent().surface().outputs())invalidateMips(targets.get(surfaceTarget(output,layer)));
        }
        geometryOutputs.forEach(output -> invalidateMips(targets.get(output)));
        if (context.worldIdentity() != null) {
            for (String source : requiredSnapshots) if (!captured.contains(source)) {
                throw new IllegalStateException("Required world snapshot was not captured: " + source);
            }
        }

        for (int index:stage("post"))executePass(index,scene);
        if(!copyStatsLogged&&pack.legacy()!=null&&passPlans!=null){
            copyStatsLogged=true;int planned=0,skipped=0;
            for(var plan:passPlans)if(plan!=null){planned++;if(!plan.copyBeforeWrite())skipped++;}
            org.enyo.lumen.client.LumenClient.LOGGER.info("Lumen {}: {} of {} fullscreen passes overwrite their outputs without a pre-pass copy",pack.name(),skipped,planned);
        }

        var result = targets.get(pack.presentation());
        if (result.width == scene.width && result.height == scene.height && result.current().texture.getFormat() == scene.getColorTexture().getFormat()) {
            encoder.copyTextureToTexture(result.current().texture, scene.getColorTexture(), 0, 0, 0, 0, 0, scene.width, scene.height);
        } else {
            try (var pass = encoder.createRenderPass(() -> "Lumen present", scene.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(present.pipeline));
                pass.setUniform("Source", result.current().view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
                pass.draw(3, 1, 0, 0);
            }
        }
        for (var target : targets.values()) if (target.spec.history()) { ensureMips(target); target.saveHistory(encoder); }
        historyValid = true;
        uniforms.commit(context);
        captured.clear();
        framePrepared = false;
    }

    private final java.util.Map<String,Integer> diagnosticPassFrames=new java.util.HashMap<>();
    private void executePass(int index,RenderTarget scene) {
        var spec=pack.passes().get(index);var program=programs.get(index);
        if(spec.compute()!=null) {
            if(!spec.compute().beforeWorld()){int width=spec.stage().equals("shadow")?pack.shadow().resolution():scene.width;int height=spec.stage().equals("shadow")?pack.shadow().resolution():scene.height;uniforms.updatePass(width,height,index);compute.dispatch(spec.compute(),uniforms);invalidateFrozenInputs();}return;
        }
        // No compute barrier here: Minecraft ends every render pass, copy and clear with a full
        // memory barrier, and compute dispatches end with their own.
        var plan=passPlan(index);
        uniforms.updatePass(plan.vw(),plan.vh(),index);
        var descriptor=RenderPassDescriptor.builder(()->"Lumen "+spec.stage()+" "+spec.name()).withRenderArea(new com.mojang.renderpearl.api.commands.RenderPass.RenderArea(plan.vx(),plan.vy(),plan.vw(),plan.vh()));
        if(plan.copyBeforeWrite()){var encoder=RenderSystem.getDevice().createCommandEncoder();for(var target:plan.preserve()){encoder.copyTextureToTexture(target.current().texture,target.next().texture,0,0,0,0,0,target.width,target.height);if(org.enyo.lumen.client.dev.RenderPerformanceProbe.ENABLED)org.enyo.lumen.client.dev.RenderPerformanceProbe.preservationBytes+=(long)target.width*target.height*target.current().texture.getFormat().blockSize();}}
        for(var target:plan.outputs())descriptor.withColorAttachment(target.next().mips.getFirst());
        // Resolve inputs first: building a stale mip chain needs its own render passes.
        var views=plan.views();
        for(int i=0;i<views.length;i++){var input=plan.inputs()[i];views[i]=input.originalDepth()?legacyDepthInput(input.source(),scene):input(input.source(),scene);}
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(descriptor.build())) {
            pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(program.pipeline));uniforms.bind(pass);if(shadows!=null)shadows.bind(pass);
            for(int i=0;i<views.length;i++)pass.setUniform(plan.inputs()[i].name(),views[i],sampler(plan.inputs()[i]));
            if(pack.legacy()!=null){
                var indices=RenderSystem.getSequentialBuffer(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
                pass.setIndexBuffer(indices.getBuffer(6),indices.type());pass.drawIndexed(6,1,0,0,0);
            }else pass.draw(3,1,0,0);
        }
        for(String output:plan.outputNames())targetWritten(output);
        for(var target:plan.flips()){target.flip();target.invalidateMips();}
        if(PACK_MATRIX_DIAGNOSTICS&&DIAGNOSTIC_PASSES.contains(spec.name())&&diagnosticPassFrames.merge(spec.name(),1,Integer::sum)==30){
            for(String output:spec.outputs())diagnosticPassImage(spec.name(),output);
        }
    }
    private PassPlan passPlan(int index){
        if(passPlans==null)passPlans=new PassPlan[pack.passes().size()];
        var plan=passPlans[index];if(plan!=null)return plan;
        var spec=pack.passes().get(index);
        var first=targets.get(spec.outputs().getFirst());int vx=0,vy=0,vw=first.width,vh=first.height;
        if(pack.legacy()!=null){String viewport=pack.legacy().properties().get("scale."+spec.name());if(viewport!=null){String[] fields=viewport.strip().split("\\s+");if(fields.length!=1&&fields.length!=3)throw new IllegalArgumentException("Invalid original viewport: "+viewport);
            float scale=Float.parseFloat(fields[0]);if(!Float.isFinite(scale)||scale<=0||scale>1)throw new IllegalArgumentException("Invalid original viewport scale: "+viewport);vw=Math.max(1,(int)(vw*scale));vh=Math.max(1,(int)(vh*scale));
            if(fields.length==3){vx=(int)(first.width*Float.parseFloat(fields[1]));vy=(int)(first.height*Float.parseFloat(fields[2]));if(vx<0||vy<0||vx+vw>first.width||vy+vh>first.height)throw new IllegalArgumentException("Original viewport exceeds its buffer: "+viewport);}
        }}
        var outputs=spec.outputs().stream().map(targets::get).toList();
        var flips=new ArrayList<NamedTarget>();var written=new java.util.LinkedHashSet<>(spec.outputs());
        for(var entry:targets.entrySet()){
            boolean flip=spec.outputs().contains(entry.getKey());
            if(pack.legacy()!=null){
                String override=pack.legacy().properties().get("flip."+spec.name()+"."+entry.getKey());
                if(override!=null)flip=Boolean.parseBoolean(override);
            }
            if(flip){flips.add(entry.getValue());written.add(entry.getKey());}
        }
        int width=first.width,height=first.height;
        boolean fullArea=vx==0&&vy==0&&vw==width&&vh==height&&outputs.stream().allMatch(target->target.width==width&&target.height==height);
        // Blended passes read their destination, which the copy initialises.
        boolean blended=pack.legacy()!=null&&pack.legacy().properties().keySet().stream().anyMatch(key->key.equals("blend."+spec.name())||key.startsWith("blend."+spec.name()+"."));
        var preserve=new ArrayList<NamedTarget>();
        if(pack.legacy()!=null){
            var reflected=pack.legacy().programs().get(spec.name()+".fsh");
            boolean extraStages=LegacyGraphicsStages.present(pack.legacy(),spec.name());
            var vertex=pack.legacy().programs().get(spec.name()+".vsh");
            boolean fullCoverage=vertex!=null&&"true".equals(vertex.directives().get("lumen.fullscreenUnitQuad"));
            for(int location=0;location<outputs.size();location++)if(!spec.outputs().get(location).equals("legacyNoOutput")
                    &&(blended||!fullArea||!fullCoverage||extraStages||reflected==null||!"true".equals(reflected.directives().get("lumen.initializedOutput."+location))))preserve.add(outputs.get(location));
        }
        boolean copy=!preserve.isEmpty();
        var inputs=spec.inputs().entrySet().stream().map(entry->InputPlan.of(entry.getKey(),entry.getValue(),pack,true)).toArray(InputPlan[]::new);
        return passPlans[index]=new PassPlan(inputs,vx,vy,vw,vh,outputs,List.copyOf(flips),copy,List.copyOf(written),new GpuTextureView[inputs.length],List.copyOf(preserve));
    }
    private void diagnosticPassImage(String passName,String output){
        var image=targets.get(output).current().texture;
        long bytes=(long)image.getWidth(0)*image.getHeight(0)*image.getFormat().blockSize();
        var buffer=RenderSystem.getDevice().createBuffer(()->"Pack pass diagnostic",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ,bytes);
        String dimension=preparedContext.dimension().substring(preparedContext.dimension().indexOf(':')+1);
        var directory=net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().getParent().resolve(".work/pack-pass-diagnostics").resolve(pack.name().replaceAll("[^A-Za-z0-9._-]","_"));
        String filename=dimension+"-"+passName+"-"+output+"-"+image.getWidth(0)+"x"+image.getHeight(0)+"-"+image.getFormat()+".bin";
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(image,buffer,0,()->{
            try(var mapped=buffer.map(true,false)){
                java.nio.file.Files.createDirectories(directory);
                try(var channel=java.nio.channels.FileChannel.open(directory.resolve(filename),java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,java.nio.file.StandardOpenOption.WRITE)){
                    var data=mapped.data();while(data.hasRemaining())channel.write(data);
                }
            }catch(Exception failure){org.enyo.lumen.client.LumenClient.LOGGER.warn("Pack pass diagnostic failed",failure);}finally{buffer.close();}
        },0);
    }
    private static int indexedSource(String source,String prefix,char first,char last){
        if(source.length()!=prefix.length()+1||!source.startsWith(prefix))return -1;
        char index=source.charAt(prefix.length());return index>=first&&index<=last?index-'0':-1;
    }
    private GpuTextureView input(String source, RenderTarget scene) { return input(source,scene,true); }
    private GpuTextureView storageInput(String source,RenderTarget scene){
        var target=targets.get(source);if(target!=null)return target.current().mips.getFirst();
        int color=indexedSource(source,"ShadowColor",'0','7');
        if(shadows!=null&&color>=0)return shadows.colorStorageView(color);
        return input(source,scene,false);
    }
    /** {@code buildMips} is false inside an open render pass, where gbuffer passes already flushed stale chains. */
    private GpuTextureView input(String source, RenderTarget scene, boolean buildMips) {
        if(source.equals("DistantDepthEmpty"))return legacyDepthTarget("Empty",scene.width,scene.height).view;
        // Converted LOD depth once Distant Horizons drew this frame; otherwise every pixel is beyond the LODs.
        if(source.equals("DistantDepth")||source.equals("DistantOpaqueDepth"))return legacyDepthTarget(captured.contains(source)?source:"Empty",scene.width,scene.height).view;
        int shadowColor=indexedSource(source,"ShadowColor",'0','7');
        if(buildMips&&shadows!=null)shadows.ensureMips(source);
        if(pack.legacy()!=null&&shadows==null&&source.startsWith("Shadow")){
            if(shadowColor>=0){ensureLegacyWhite();return legacyWhite.view;}
            if(SHADOW_DEPTHS.contains(source))return emptyLegacyShadow();
        }
        if(pack.legacy()!=null&&source.equals("SceneDepth")&&captured.contains("LegacyDepth"))return legacyDepth.view;
        if(pack.legacy()!=null&&source.equals("WorldDepth")&&!captured.contains("WorldDepth"))return scene.getDepthTextureView();
        if(source.startsWith("layer:")){var parts=source.split(":");return targetView(targets.get(surfaceTarget(parts[1],Integer.parseInt(parts[2]))),buildMips);}
        int translucentLayer=indexedSource(source,"TranslucentDepth",'1','3');
        if(translucentLayer>=0)return surfaceDepth(translucentLayer).view;
        if(source.equals("TranslucentDepth"))return translucentDepth.view;
        if (source.equals("ShadowDepth")||source.equals("ShadowDepthCompare")) return shadows.depthView();
        if(source.equals("ShadowOpaqueDepth")||source.equals("ShadowOpaqueDepthCompare"))return shadows.opaqueDepthView();
        if(shadowColor>=0)return shadows.colorView(shadowColor);
        if (source.equals("SceneColor")) return scene.getColorTextureView();
        if (source.equals("SceneDepth") && captured.contains("WorldDepth")) return snapshots.get("WorldDepth").view;
        if (source.equals("SceneDepth") || source.equals("HandDepth")) {
            if (scene.getDepthTextureView() == null) throw new IllegalStateException("SceneDepth is unavailable on this render target.");
            return scene.getDepthTextureView();
        }
        if (WORLD_SNAPSHOTS.contains(source)) {
            if (!captured.contains(source)) throw new IllegalStateException("Missing snapshot: " + source);
            return snapshots.get(source).view;
        }
        if (source.startsWith("history:")) return targets.get(source.substring(8)).history().view;
        if(ATLASES.contains(source)){if(materials==null)throw new IllegalStateException("Pack atlas inputs require material support");return materials.atlasView(source);}
        if(source.startsWith("resource:"))return net.minecraft.client.Minecraft.getInstance().getTextureManager().getTexture(net.minecraft.resources.Identifier.parse(source.substring(9))).getTextureView();
        if(source.equals("Lightmap"))return net.minecraft.client.Minecraft.getInstance().gameRenderer.lightmap();
        if (source.startsWith("texture:")) return textures.get(source.substring(8)).view;
        return targetView(targets.get(source),buildMips);
    }
    private GpuTextureView targetView(NamedTarget target,boolean buildMips){
        if(buildMips)ensureMips(target);
        return target.current().view;
    }

    private void allocateTargets(int width, int height) {
        passPlans = null; frozenGeneration.clear(); targetWrites.clear();
        peeledDepths.forEach(StaticTexture::close);peeledDepths.clear();
        if(translucentDepth!=null){translucentDepth.close();translucentDepth=null;}
        targets.values().forEach(NamedTarget::close);
        targets.clear();
        long bytes = (pack.shadow() == null ? 0 : shadowAllocationBytes())
                +(pack.translucent()==null?0:12L*width*height);
        for (var spec : pack.targets().values()) {
            long area = (long)spec.resolveWidth(width) * spec.resolveHeight(height);
            bytes += area * GpuFormat.valueOf(spec.format()).blockSize() * (spec.history() ? 3 : 2) * (spec.mipmaps() ? 4 : 3) / 3;
        }
        if(pack.translucent()!=null&&pack.translucent().surface()!=null) {
            long perLayer=4L*width*height;
            for(String name:pack.translucent().surface().outputs())perLayer+=2L*width*height*GpuFormat.valueOf(pack.targets().get(name).format()).blockSize();
            bytes+=perLayer*(surfaceLayerCount()-1);
        }
        if (bytes > 2L * 1024 * 1024 * 1024) throw new IllegalStateException("Pack render targets exceed the 2 GiB allocation budget at this resolution; reduce target scales or window size.");
        try {
            var storageTargets=new java.util.HashSet<String>();var computeImages=StorageShader.computeImages(pack);for(var pass:pack.passes())if(pass.compute()!=null)pass.inputs().forEach((name,input)->{if(computeImages.contains(name))storageTargets.add(input.source());});
            for (var spec : pack.targets().entrySet()) targets.put(spec.getKey(), new NamedTarget(spec.getKey(), spec.getValue(), width, height,resources,"scene-target",storageTargets.contains(spec.getKey())?NamedTarget.STORAGE_USAGE:0));
            if(pack.translucent()!=null&&pack.translucent().surface()!=null) {
                var device=RenderSystem.getDevice();
                translucentDepth=new StaticTexture(resources.texture("depth/translucent/0",GpuTexture.USAGE_RENDER_ATTACHMENT|GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_COPY_SRC,GpuFormat.D32_FLOAT,width,height,1),true);
                translucentDepth.view=device.createTextureView(translucentDepth.texture);
                for(int layer=1;layer<surfaceLayerCount();layer++) {
                    var peeled=new StaticTexture(resources.texture("depth/translucent/"+layer,translucentDepth.texture.usage(),GpuFormat.D32_FLOAT,width,height,1),true);peeled.view=device.createTextureView(peeled.texture);peeledDepths.add(peeled);
                    for(String output:pack.translucent().surface().outputs()){String name=surfaceTarget(output,layer);targets.put(name,new NamedTarget(name,pack.targets().get(output),width,height,resources));}
                }
            }
        } catch (RuntimeException exception) {
            targets.values().forEach(NamedTarget::close);targets.clear();
            peeledDepths.forEach(StaticTexture::close);peeledDepths.clear();
            if(translucentDepth!=null){translucentDepth.close();translucentDepth=null;}
            throw exception;
        }
        sceneWidth = width; sceneHeight = height;
    }

    private void invalidateMips(NamedTarget target) { target.invalidateMips(); }
    /** Builds the mip chain only when level 0 changed since it was last built. */
    void ensureMips(NamedTarget target) {
        if (target.mipLevels == 1 || !target.mipsStale()) return;
        generateMips(target);
        if(org.enyo.lumen.client.dev.RenderPerformanceProbe.ENABLED)org.enyo.lumen.client.dev.RenderPerformanceProbe.mipChains++;
        target.mipsGenerated();
    }
    private Map<String,List<String>> mipDemand;
    void flushMips(String family) {
        if(pack.legacy()==null){
            // Native geometry has a fixed shadow ABI; conservatively prepare all its maps.
            if(shadows!=null&&!family.equals("shadow:casters"))shadows.ensureAllMips();
            return;
        }
        if(mipDemand==null)mipDemand=org.enyo.lumen.client.pack.LegacyMipDemand.plan(pack.legacy());
        for(String source:mipDemand.getOrDefault(family,List.of())){
            var target=targets.get(source);if(target!=null)ensureMips(target);
            else if(shadows!=null)shadows.ensureMips(source);
        }
    }
    private void generateMips(NamedTarget target) {
        if (target.mipLevels == 1) return;
        var format = target.current().texture.getFormat();
        var areaProgram = mipProgram(format,false);
        var evenProgram = mipProgram(format,true);
        areaProgram.compile();evenProgram.compile();
        var areaPipeline=NativePipelines.resolve(areaProgram.pipeline);
        var evenPipeline=NativePipelines.resolve(evenProgram.pipeline);
        var image=target.current();
        var sampler=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        for (int level = 1; level < target.mipLevels; level++) {
            int sourceWidth=Math.max(1,target.width>>(level-1)),sourceHeight=Math.max(1,target.height>>(level-1));
            try (var pass = encoder.createRenderPass(image.mipPasses.get(level-1))) {
                pass.setPipeline(evenMipSize(sourceWidth,sourceHeight)?evenPipeline:areaPipeline);
                pass.setUniform("Source", image.mips.get(level - 1), sampler);
                pass.draw(3, 1, 0, 0);
            }
        }
    }
    static boolean evenMipSize(int width,int height){return (width==1||(width&1)==0)&&(height==1||(height&1)==0);}
    private ShaderProgram mipProgram(GpuFormat format,boolean even) {
        // Float32 filtering is optional on Vulkan devices. Keep texelFetch reduction as fallback.
        // lumen.benchmark.areaMips: A/B switch for frame-time comparisons.
        even=even&&!Boolean.getBoolean("lumen.benchmark.areaMips");
        even=even&&linearMipFormats.computeIfAbsent(format,key->{
            var device=(com.mojang.renderpearl.backend.vulkan.VulkanDevice)((org.enyo.lumen.mixin.client.GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend();
            try(var stack=org.lwjgl.system.MemoryStack.stackPush()){
                var properties=org.lwjgl.vulkan.VkFormatProperties.calloc(stack);
                org.lwjgl.vulkan.VK10.vkGetPhysicalDeviceFormatProperties(device.vkDevice().getPhysicalDevice(),com.mojang.renderpearl.backend.vulkan.VulkanConst.toVk(key),properties);
                return (properties.optimalTilingFeatures()&org.lwjgl.vulkan.VK10.VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT)!=0;
            }
        });
        return mipPrograms.computeIfAbsent(new MipKey(format,even), key -> new ShaderProgram(generation + "/mip_" + key.format().name().toLowerCase(Locale.ROOT)+(key.even()?"_even":"_area"),
                ShaderProgram.FULLSCREEN_VERTEX, key.even()?ShaderProgram.EVEN_MIP_FRAGMENT:ShaderProgram.MIP_FRAGMENT, List.of("Source"), List.of(key.format()), false));
    }

    private long shadowAllocationBytes() {
        var shadow=pack.shadow();long total=0;
        for(int size=shadow.resolution();size>0;size>>=1){total+=(long)size*size*(shadow.depthMipmaps()?12:8);if(!shadow.depthMipmaps())break;}
        for(var color:shadow.colors())for(int size=shadow.resolution();size>0;size>>=1){total+=(long)size*size*GpuFormat.valueOf(color.format()).blockSize();if(!color.mipmaps())break;}
        return total;
    }
    private void uploadTextures() {
        textures.values().forEach(StaticTexture::close);
        textures.clear();
        var device = RenderSystem.getDevice();
        try {
            for (var asset : pack.textures().entrySet()) {
                var lease=resources.asset(asset.getValue(),()->uploadTexture(asset.getKey(),asset.getValue()));
                textures.put(asset.getKey(),new StaticTexture(lease));
            }
        } catch (RuntimeException exception) {
            textures.values().forEach(StaticTexture::close); textures.clear();
            throw new IllegalStateException("Could not upload pack texture: " + exception.getMessage(), exception);
        }
    }

    private static StaticTexture uploadTexture(String name,NativeShaderPack.Texture asset){
        if(asset.raw()!=null){var uploaded=RawTextureUpload.upload(name,asset);var result=new StaticTexture(uploaded.texture());result.view=uploaded.view();return result;}
        var device=RenderSystem.getDevice();
        try(var image=NativeImage.read(new java.io.ByteArrayInputStream(asset.png()))){
            var result=new StaticTexture(device.createTexture("Lumen static "+name,GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING,GpuFormat.RGBA8_UNORM,image.getWidth(),image.getHeight(),1,1));
            try{result.view=device.createTextureView(result.texture);device.createCommandEncoder().writeToTexture(result.texture,image);return result;}
            catch(RuntimeException e){result.close();throw e;}
        }catch(IOException e){throw new IllegalStateException("Could not upload "+name,e);}
    }
    @Override public void close() {
        if(watchingWorld){watchingWorld=false;WorldGeometryChanges.unwatch();}
        RenderSystem.assertOnRenderThread();
        targets.values().forEach(NamedTarget::close); targets.clear();
        textures.values().forEach(StaticTexture::close); textures.clear();
        snapshots.values().forEach(StaticTexture::close); snapshots.clear(); captured.clear();
        programs.stream().filter(java.util.Objects::nonNull).forEach(ShaderProgram::retire); present.retire(); mipPrograms.values().forEach(ShaderProgram::retire);
        TerrainPassHooks.forget(this);
        terrainPrograms.values().forEach(TerrainProgram::retire); terrainPrograms.clear();
        surfacePrograms.values().forEach(TerrainProgram::retire);surfacePrograms.clear();
        peeledPrograms.values().forEach(map->map.values().forEach(TerrainProgram::retire));peeledPrograms.clear();peeledDepths.forEach(StaticTexture::close);peeledDepths.clear();
        if(translucentDepth!=null){translucentDepth.close();translucentDepth=null;}
        geometryPrograms.values().forEach(cache -> cache.values().forEach(GeometryProgram::retire));
        geometryPrograms.clear(); geometryPipelines.clear();
        terrainPipelines.clear();legacyFeedback.clear();if(legacyWhite!=null){legacyWhite.close();legacyWhite=null;}
        if(legacyShadowEmpty!=null){legacyShadowEmpty.close();legacyShadowEmpty=null;}
        if(legacyCompareNearest!=null){legacyCompareNearest.close();legacyCompareNearest=null;}if(legacyCompareLinear!=null){legacyCompareLinear.close();legacyCompareLinear=null;}
        if(legacyDepth!=null){legacyDepth.close();legacyDepth=null;}if(legacyDepthProgram!=null){legacyDepthProgram.retire();legacyDepthProgram=null;}
        legacyDepthViews.values().forEach(StaticTexture::close);legacyDepthViews.clear();
        if(legacyDepthConversion!=null){legacyDepthConversion.retire();legacyDepthConversion=null;}
        framePrepared = false;
        uniforms.close(); sceneWidth = sceneHeight = 0; historyValid = false;
        drawMaterials.close();
        if (shadows != null) shadows.close();
        if (materialLease != null) materialLease.close();
        if (distant != null) distant.close();
        if (horizons != null) horizons.close();
        if (compute != null) compute.close();
    }

    static final class StaticTexture implements AutoCloseable {
        final GpuTexture texture;
        GpuTextureView view;
        private SharedResourcePool<Object,StaticTexture>.Lease lease;
        private SharedResourcePool<Object,GpuTexture>.Lease textureLease;
        StaticTexture(GpuTexture texture) { this.texture = texture; }
        StaticTexture(SharedResourcePool<Object,GpuTexture>.Lease textureLease,boolean shared){this.texture=textureLease.value();this.textureLease=textureLease;}
        StaticTexture(SharedResourcePool<Object,StaticTexture>.Lease lease){this.texture=lease.value().texture;this.view=lease.value().view;this.lease=lease;}
        @Override public void close() {if(lease!=null){lease.close();return;} if (view != null) view.close(); if(textureLease!=null)textureLease.close();else texture.close(); }
    }
}
