package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.IndexType;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.chunk.*;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.LevelShadowAccessor;
import org.enyo.lumen.mixin.client.ViewAreaShadowAccessor;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryStack;
import java.util.*;

/** Independent directional terrain pass, owned and retired with its shader pack. */
public final class ShadowRenderer implements AutoCloseable {
    public static ShadowRenderer drawing;
    public final ShadowCamera camera = new ShadowCamera();
    public FrameContext context;
    private final NativeShaderPack.Shadow spec;
    private final NativeShaderPack pack;
    private final VulkanPackRenderer owner;
    private final String generation;
    private record Key(RenderPipeline pipeline,String stage,boolean translucent,int materialId) { }
    private final Map<Key, ShadowProgram> programs = new HashMap<>();
    private final Map<RenderPipeline,Key> casterSources = new IdentityHashMap<>();
    private final Set<RenderPipeline> owned=Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<NamedTarget> colors=new ArrayList<>();
    private GpuTexture opaqueDepth;
    private GpuTextureView opaqueView;
    private ShadowGeometryRenderer geometry;
    private SodiumShadowRenderer sodium;
    private final ArrayList<SectionRenderDispatcher.RenderSection> vanillaCasters=new ArrayList<>(),savedVisible=new ArrayList<>();
    private boolean translucent;
    private GpuSampler comparisonNearest,comparisonLinear;
    private ShaderProgram depthMipProgram;
    private final Map<GpuTexture,List<GpuTextureView>> mipViews=new IdentityHashMap<>();
    private final List<GpuTextureView> unusedColorMips=new ArrayList<>();
    private int mipLevels=1;
    private GpuTexture depth;
    private GpuTextureView view;
    private GpuTextureView depthAttachment;
    private GpuTexture unusedColor;
    private GpuTextureView unusedColorView;
    private GpuBuffer uniform;
    private boolean rendered;
    private boolean depthMipsStale,opaqueMipsStale;
    public int casterSections;
    public int casterEntities,casterBlockEntities;
    void releaseWorld(){context=null;sodium=null;vanillaCasters.clear();savedVisible.clear();}
    public ShadowRenderer(String generation,NativeShaderPack pack,VulkanPackRenderer owner) {this.generation=generation;this.pack=pack;this.spec=pack.shadow();this.owner=owner;}
    public GpuTexture depthTexture() { return depth; }
    public GpuTextureView depthView() { return view; }
    public GpuTextureView opaqueDepthView(){return opaqueView;}
    public GpuTexture opaqueDepthTexture(){return opaqueDepth;}
    public GpuTextureView colorView(int index){return colors.get(index).current().view;}
    GpuTextureView colorStorageView(int index){return colors.get(index).current().mips.getFirst();}
    public GpuTexture colorTexture(int index){return colors.get(index).current().texture;}
    public boolean owns(RenderPipeline pipeline){return owned.contains(pipeline);}
    public RenderPipeline currentCasterPipeline(RenderPipeline pipeline) {
        var source=casterSources.get(pipeline);
        return source==null?pipeline:pipeline(source.pipeline(),source.stage(),source.materialId());
    }
    public boolean translucent(){return translucent;}
    public GpuSampler comparisonSampler(boolean linear) {
        if(linear){if(comparisonLinear==null)comparisonLinear=ShadowComparisonSampler.create(true);return comparisonLinear;}
        if(comparisonNearest==null)comparisonNearest=ShadowComparisonSampler.create(false);return comparisonNearest;
    }
    public static List<String> samplers(NativeShaderPack.Shadow spec) {
        var result=new ArrayList<>(List.of("ShadowDepth","ShadowOpaqueDepth","ShadowDepthCompare","ShadowOpaqueDepthCompare"));
        for(int i=0;i<spec.colors().size();i++)result.add("ShadowColor"+i);return result;
    }
    public void bindTextures(RenderPass pass) {
        var sampler=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST,true);
        pass.bindTexture("ShadowDepth",view,sampler);pass.bindTexture("ShadowOpaqueDepth",opaqueView,sampler);
        pass.bindTexture("ShadowDepthCompare",view,comparisonSampler(false));pass.bindTexture("ShadowOpaqueDepthCompare",opaqueView,comparisonSampler(false));
        for(int i=0;i<colors.size();i++)pass.bindTexture("ShadowColor"+i,colors.get(i).current().view,sampler);
    }
    public boolean rendered() { return rendered; }
    public int pipelineCount(){return programs.size();}
    public NativeShaderPack.Shadow spec() { return spec; }
    public LegacyMaterialMap materialIds(){return owner.legacyMaterialIds();}
    public void bindDrawMaterial(RenderPass pass,int id){owner.bindDrawMaterial(pass,id);}
    com.mojang.blaze3d.buffers.GpuBuffer uniformBuffer(){return uniform;}
    private final java.util.List<SharedResourcePool<Object,GpuTexture>.Lease> sharedTextures=new java.util.ArrayList<>();
    private GpuTexture sharedTexture(String role,int usage,GpuFormat format,int width,int height,int levels){var lease=owner.resources().texture(role,usage,format,width,height,levels);sharedTextures.add(lease);return lease.value();}
    void resetHistory(com.mojang.blaze3d.systems.CommandEncoder encoder){colors.forEach(color->color.reset(encoder));}
    public void prepare(FrameContext context) {
        this.context = context;
        if (depth == null) {
            var device = RenderSystem.getDevice();
            mipLevels=spec.depthMipmaps()?32-Integer.numberOfLeadingZeros(spec.resolution()):1;
            depth = sharedTexture("shadow/depth", GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST,
                    GpuFormat.D32_FLOAT, spec.resolution(), spec.resolution(), mipLevels);
            view = device.createTextureView(depth);depthAttachment=device.createTextureView(depth,0,1);
            // Without translucent casters the opaque map equals the full map; share it instead of copying.
            if(spec.translucent()){
                opaqueDepth=sharedTexture("shadow/opaque",depth.usage(),GpuFormat.D32_FLOAT,spec.resolution(),spec.resolution(),mipLevels);
                opaqueView=device.createTextureView(opaqueDepth);
            }else{opaqueDepth=depth;opaqueView=view;}
            for(int i=0;i<spec.colors().size();i++) {
                var color=spec.colors().get(i);
                colors.add(new NamedTarget("shadowColor"+i,new NativeShaderPack.Target(color.format(),1,spec.resolution(),spec.resolution(),
                    false,!color.clearEachFrame(),color.mipmaps(),color.clear()),spec.resolution(),spec.resolution(),owner.resources(),"shadow-target",StorageShader.computeImages(pack).contains("shadowcolorimg"+i)?NamedTarget.STORAGE_USAGE:0,true));
            }
            // Minecraft's pass API currently requires a non-null first color
            // attachment. No fragment output or color writes use this image.
            if(spec.depthMipmaps())unusedColor = sharedTexture("shadow/unusedColor", GpuTexture.USAGE_RENDER_ATTACHMENT,
                    GpuFormat.RGBA8_UNORM, spec.resolution(), spec.resolution(), mipLevels);
            if(unusedColor!=null)unusedColorView = device.createTextureView(unusedColor);
            uniform = device.createBuffer(() -> "LumenShadow", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 176);
        }
        camera.update(context, spec); rendered = false;depthMipsStale=false;opaqueMipsStale=false; casterSections = 0;casterEntities=0;casterBlockEntities=0;
        if(pack.legacy()!=null){camera.legacy(context,spec);camera.cullingDirective(pack.legacy().properties().get("shadow.culling"));}
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearDepthTexture(depth, 1);
        if(opaqueDepth!=depth)encoder.clearDepthTexture(opaqueDepth,1);colors.forEach(color->color.beginFrame(encoder));
        try (var stack = MemoryStack.stackPush()) {
            var data = Std140Builder.onStack(stack, 176);
            data.putMat4f(camera.matrix).putMat4f(new Matrix4f(camera.matrix).invert())
                    .putVec4(spec.resolution(), 1f / spec.resolution(), spec.distance(), camera.valid ? 1 : 0)
                    .putVec4(camera.direction.x, camera.direction.y, camera.direction.z, camera.moon?1:0)
                    .putVec4(spec.receiverBias(), spec.slopeBias(), spec.constantBias(), 0);
            encoder.writeToBuffer(uniform.slice(), data.get());
        }
    }
    public void bind(RenderPass pass) { if (uniform != null) pass.setUniform("LumenShadow", uniform); }
    public RenderPipeline pipeline(RenderPipeline original) {
        return pipeline(original,"terrain");
    }
    void prepareTerrain(RenderPipeline original){boolean previous=translucent;translucent=original.getLocation().getPath().endsWith("translucent_terrain");try{pipeline(original);}finally{translucent=previous;}}
    private RenderPipeline pipeline(RenderPipeline original,String stage) {
        return pipeline(original,stage,-1);
    }
    private RenderPipeline pipeline(RenderPipeline original,String stage,int materialId){
        var program=program(original,stage);
        program.compile();return program.pipeline;
    }
    private ShadowProgram program(RenderPipeline original,String stage){
        var key=new Key(original,stage,translucent,pack.legacy()==null||stage.equals("terrain")?-1:LegacyDrawInputs.DYNAMIC);
        return programs.computeIfAbsent(key,k->{
            var created=new ShadowProgram(generation,programs.size(),original,pack,stage,translucent,k.materialId());
            owner.registerShadowPipeline(created.pipeline);owned.add(created.pipeline);casterSources.put(created.pipeline,k);return created;
        });
    }
    /** Creates the caster for {@link #geometryPipeline} and starts its compiles on the worker pool; null when the original renders unchanged. */
    ShadowProgram prewarmGeometry(RenderPipeline original,GeometryStage stage){
        if(!GeometryProgram.supported(original)||original.getLocation().getPath().contains("glint"))return null;
        var program=program(original,stage==GeometryStage.ENTITY?"entities":"blockEntities");program.prewarm();return program;
    }
    void registerPipelines(ComputeGraph compute){programs.values().forEach(program->compute.register(program.pipeline));}
    public RenderPipeline geometryPipeline(RenderPipeline original,GeometryStage stage) {
        return geometryPipeline(original,stage,-1);
    }
    public RenderPipeline geometryPipeline(RenderPipeline original,GeometryStage stage,int materialId){
        if(!GeometryProgram.supported(original)||original.getLocation().getPath().contains("glint"))return original;
        return pipeline(original,stage==GeometryStage.ENTITY?"entities":"blockEntities",materialId);
    }
    void bindLegacy(RenderPass pass,RenderPipeline pipeline){
        if(pack.legacy()==null)return;
        var key=casterSources.get(pipeline);var program=key==null?null:programs.get(key);
        if(program!=null&&program.legacy!=null)owner.bindLegacyInputs(pass,program.legacy.name);
    }
    public RenderPass pass(CommandEncoder encoder) {
        var descriptor=RenderPassDescriptor.create(() -> "Lumen directional shadow casters")
                .withDepthAttachment(depthAttachment, OptionalDouble.empty())
                .withRenderArea(new RenderPass.RenderArea(0, 0, spec.resolution(), spec.resolution()));
        colors.forEach(color->descriptor.withColorAttachment(color.current().mips.getFirst()));
        owner.flushMips("shadow:casters"); // Caster inputs cannot build mip chains inside the pass.
        var pass=encoder.createRenderPass(descriptor);owner.bindShadowCaster(pass);bind(pass);TerrainPassHooks.registerShadow(pass,this);return pass;
    }
    public void render() {
        if (rendered) return;
        if (camera.valid) {
            if (drawing != null) throw new IllegalStateException("Nested shadow rendering");
            owner.flushMips("shadow:casters"); // Persistent previous contents, before any caster writes.
            drawing = this;
            var modelView=RenderSystem.getModelViewStack();modelView.pushMatrix().identity();
            try {
                translucent=false;
                if(spec.terrain())terrain();
                if(spec.entities()||spec.blockEntities()) {
                    if(geometry==null)geometry=new ShadowGeometryRenderer();geometry.prepare(this);geometry.opaque();
                }
                if(opaqueDepth!=depth)RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(depth,opaqueDepth,0,0,0,0,0,spec.resolution(),spec.resolution());
                if(spec.translucent()){translucent=true;if(spec.terrain())terrain();if(geometry!=null)geometry.translucent();}
            } finally {
                try{if(geometry!=null)geometry.finish();}
                finally{try{if(sodium!=null)sodium.finish();}finally{translucent=false;modelView.popMatrix();drawing=null;}}
            }
        }
        if(camera.valid)owner.shadowMips(colors);
        depthMipsStale=camera.valid;opaqueMipsStale=camera.valid;
        // Minecraft 26.2: not every pass that samples shadow maps goes through flushMips/input (passes
        // opened by 26.2-only hooks bind them directly), so the chains are rebuilt right after drawing.
        ensureAllMips();
        rendered = true;
    }
    void ensureMips(String source){
        // Never build a mip chain of an attachment while the shadow pass is writing it.
        if(drawing!=null)return;
        if(source.equals("ShadowDepth")||source.equals("ShadowDepthCompare")){
            if(depthMipsStale){depthMips(depth);depthMipsStale=false;if(opaqueDepth==depth)opaqueMipsStale=false;}
        }else if(source.equals("ShadowOpaqueDepth")||source.equals("ShadowOpaqueDepthCompare")){
            if(opaqueMipsStale){depthMips(opaqueDepth);opaqueMipsStale=false;if(opaqueDepth==depth)depthMipsStale=false;}
        }else if(source.length()==12&&source.startsWith("ShadowColor")&&source.charAt(11)>='0'&&source.charAt(11)<='7'){
            int index=source.charAt(source.length()-1)-'0';if(index<colors.size())owner.ensureMips(colors.get(index));
        }
    }
    void ensureAllMips(){
        ensureMips("ShadowDepth");ensureMips("ShadowOpaqueDepth");
        if(drawing==null)for(var color:colors)owner.ensureMips(color);
    }
    void colorWritten(String source){
        if(source.length()==12&&source.startsWith("ShadowColor")&&source.charAt(11)>='0'&&source.charAt(11)<='7'){
            int index=source.charAt(11)-'0';if(index<colors.size())colors.get(index).invalidateMips();
        }
    }
    private void depthMips(GpuTexture texture) {
        if(mipLevels<=1)return;
        if(depthMipProgram==null)depthMipProgram=new ShaderProgram(generation+"/shadow_depth_mips",ShaderProgram.FULLSCREEN_VERTEX,"""
            #version 450
            uniform sampler2D DepthSource;
            void main(){ivec2 p=ivec2(gl_FragCoord.xy)*2;ivec2 limit=textureSize(DepthSource,0)-1;
                gl_FragDepth=(texelFetch(DepthSource,min(p,limit),0).r+texelFetch(DepthSource,min(p+ivec2(1,0),limit),0).r
                    +texelFetch(DepthSource,min(p+ivec2(0,1),limit),0).r+texelFetch(DepthSource,min(p+ivec2(1,1),limit),0).r)*0.25;}
            """,List.of("DepthSource"),List.of(GpuFormat.RGBA8_UNORM),false,
            new com.mojang.blaze3d.pipeline.DepthStencilState(com.mojang.blaze3d.platform.CompareOp.ALWAYS_PASS,true),false);
        depthMipProgram.compile();var device=RenderSystem.getDevice();
        // Per-level views live as long as the shadow maps instead of being recreated every frame.
        var views=mipViews.computeIfAbsent(texture,ignored->{var created=new ArrayList<GpuTextureView>();for(int level=0;level<mipLevels;level++)created.add(device.createTextureView(texture,level,1));return created;});
        if(unusedColorMips.isEmpty())for(int level=0;level<mipLevels;level++)unusedColorMips.add(device.createTextureView(unusedColor,level,1));
        for(int level=1;level<mipLevels;level++){var source=views.get(level-1);var dest=views.get(level);var color=unusedColorMips.get(level);
            try(var pass=device.createCommandEncoder().createRenderPass(RenderPassDescriptor.create(()->"Lumen shadow depth mip")
                .withColorAttachment(color).withDepthAttachment(dest,OptionalDouble.empty()).withRenderArea(new RenderPass.RenderArea(0,0,spec.resolution()>>level,spec.resolution()>>level)))) {
                pass.setPipeline(depthMipProgram.pipeline);pass.bindTexture("DepthSource",source,RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));pass.draw(3,1,0,0);
            }
        }
    }
    private void terrain(){if(FabricLoader.getInstance().isModLoaded("sodium")){if(sodium==null)sodium=new SodiumShadowRenderer();sodium.render(this);}else vanilla();}
    private void vanilla() {
        var client = Minecraft.getInstance();
        var access = (LevelShadowAccessor)client.levelRenderer;
        var area = access.lumen$viewArea();
        if (area == null) return;
        var visible = access.lumen$visibleSections();
        savedVisible.clear();savedVisible.addAll(visible);
        ChunkSectionsToRender chunks;
        try {
            visible.clear();
            if(!translucent){vanillaCasters.clear();for (var section : ((ViewAreaShadowAccessor)area).lumen$sections()) {
                // Sections without compiled geometry produce no draws; skip the frustum test.
                if (!section.getSectionMesh().hasRenderableLayers()) continue;
                var origin = section.getRenderOrigin();
                if (camera.intersects(origin.getX(), origin.getY(), origin.getZ(), context)) vanillaCasters.add(section);
            }}
            visible.addAll(vanillaCasters);
            casterSections = visible.size();
            chunks = client.levelRenderer.prepareChunkRenders(new Matrix4f());
        } finally { visible.clear(); visible.addAll(savedVisible);savedVisible.clear(); }
        var layers = translucent?List.of(ChunkSectionLayer.TRANSLUCENT):List.of(ChunkSectionLayer.SOLID, ChunkSectionLayer.CUTOUT);
        layers.forEach(layer -> pipeline(layer.pipeline()));
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        var defaultBuffer = chunks.maxIndicesRequired() == 0 ? null : indices.getBuffer(chunks.maxIndicesRequired());
        try (var pass = pass(RenderSystem.getDevice().createCommandEncoder())) {
            RenderSystem.bindDefaultUniforms(pass);
            pass.bindTexture("Sampler0", chunks.textureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.bindTexture("Sampler2", client.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            for (var layer : layers) {
                pass.setPipeline(pipeline(layer.pipeline()));
                for (var draws : chunks.drawGroupsPerLayer().get(layer).values()) if (!draws.isEmpty()) {
                    pass.drawMultipleIndexed(draws, defaultBuffer, defaultBuffer == null ? null : indices.type(), List.of("ChunkSection"), chunks.chunkSectionInfos());
                }
            }
        }
    }
    @Override public void close() {
        programs.values().forEach(ShadowProgram::retire); programs.clear();
        owned.clear();casterSources.clear();colors.forEach(NamedTarget::close);colors.clear();if(geometry!=null){geometry.close();geometry=null;}
        if(comparisonNearest!=null)comparisonNearest.close();if(comparisonLinear!=null)comparisonLinear.close();comparisonNearest=null;comparisonLinear=null;
        if(depthMipProgram!=null){depthMipProgram.retire();depthMipProgram=null;}
        mipViews.values().forEach(levels->levels.forEach(GpuTextureView::close));mipViews.clear();unusedColorMips.forEach(GpuTextureView::close);unusedColorMips.clear();
        if(opaqueView!=null&&opaqueView!=view)opaqueView.close();opaqueView=null;opaqueDepth=null;
        if(depthAttachment!=null){depthAttachment.close();depthAttachment=null;}if (view != null) view.close();  if (uniform != null) uniform.close();
        if (unusedColorView != null) unusedColorView.close(); sharedTextures.forEach(SharedResourcePool.Lease::close);sharedTextures.clear();
        view = null; depth = null; uniform = null;
        unusedColor = null; unusedColorView = null; context = null; rendered = false;
        sodium=null;
        vanillaCasters.clear();savedVisible.clear();
    }
}
