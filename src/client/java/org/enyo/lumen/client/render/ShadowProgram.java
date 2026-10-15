package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.*;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;
import java.util.*;

/** Native geometry decoding with pack-authored light-space deformation and MRT fragments. */
public final class ShadowProgram {
    public static final String UNIFORM = """
            layout(std140) uniform LumenShadow {
                mat4 shadowViewProjection;
                mat4 inverseShadowViewProjection;
                vec4 shadowMapInfo;
                vec4 shadowLight;
                vec4 shadowBias;
            };
            """;
    public final RenderPipeline pipeline;
    private final RenderPipeline original;
    private final List<Identifier> ids;
    private final boolean sodium, cutout, translucent;
    private final String stage;
    private final NativeShaderPack pack;
    private final NativeShaderPack.ShadowCaster custom;
    private Set<String> inputs;
    final LegacyDraw legacy;
    private final String shaderKey;
    ShadowProgram(String generation,int index,RenderPipeline original,NativeShaderPack pack,String stage,boolean translucent) {
        this(generation,index,original,pack,stage,translucent,-1);
    }
    ShadowProgram(String generation,int index,RenderPipeline original,NativeShaderPack pack,String stage,boolean translucent,int materialId){
        this.original=original;this.pack=pack;this.stage=stage;this.translucent=translucent;
        sodium=original.getLocation().getNamespace().equals("sodium");cutout=original.getLocation().getPath().contains("cutout");
        legacy=pack.legacy()==null?null:new LegacyDraw(pack,original.getVertexShader().getPath().equals("core/rendertype_lightning")?org.enyo.lumen.client.pack.LegacyDrawPrograms.select(pack.legacy(),"shadow_lightning"):org.enyo.lumen.client.pack.LegacyDrawPrograms.shadowProgram(pack.legacy(),stage,translucent,cutout),List.of(),sodium,true,materialId,stage.equals("terrain")?(translucent?17:cutout?10:8):stage.equals("entities")?11:12);
        if(legacy!=null)legacy.nativeDefines(original);
        custom=pack.shadow().programs().get(stage);
        shaderKey=legacy==null?generation+"/shadow_"+index:LegacyShaderIdentity.key(generation,"shadow/"+stage+"/"+sodium+"/"+cutout+"/"+translucent,original,materialId);
        String id=generation+"/shadow_"+index;
        ids=List.of(Identifier.fromNamespaceAndPath("lumen",shaderKey+"/vertex"),Identifier.fromNamespaceAndPath("lumen",shaderKey+"/fragment"));
        var spec=pack.shadow();
        var builder=RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath(sodium?"sodium":"lumen",id))
            .withVertexShader(ids.get(0)).withFragmentShader(ids.get(1)).withCull(false)
            .withPrimitiveTopology(original.getPrimitiveTopology())
            .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL,true,spec.slopeBias(),spec.constantBias()));
        original.getBindGroupLayouts().forEach(builder::withBindGroupLayout);
        var bindings=BindGroupLayout.builder();
        for(String name:List.of("LumenFrame","LumenPass","LumenCamera","LumenWorld","LumenShadow","LumenEnvironment"))bindings.withUniform(name,UniformType.UNIFORM_BUFFER);
        if(pack.materials()!=null)for(String name:List.of("LumenMaterialTexture","LumenNormalTexture","LumenSpecularTexture"))bindings.withSampler(name);
        if(legacy!=null)legacy.bindings(bindings,original);
        builder.withBindGroupLayout(bindings.build());
        original.getShaderDefines().flags().forEach(builder::withShaderDefine);
        original.getShaderDefines().values().forEach((name,value)->builder.withShaderDefine(name,Float.parseFloat(value)));

        var formats=spec.colors();for(int i=0;i<formats.size();i++){var format=GpuFormat.valueOf(formats.get(i).format());builder.withColorTargetState(i,legacy!=null?legacy.target(i,format,Optional.empty()):new ColorTargetState(Optional.empty(),format,ColorTargetState.WRITE_ALL));}
        var bindingsPerBuffer=original.getVertexFormatBindings();for(int i=0;i<bindingsPerBuffer.length;i++)if(bindingsPerBuffer[i]!=null)builder.withVertexBinding(i,bindingsPerBuffer[i]);
        pipeline=legacy!=null?TranslucentShader.build(builder):builder.build();
        if(legacy!=null)legacy.registerStages(pipeline);
        if(legacy!=null&&legacy.meshNeeded(LegacyDraw.format(original),stage.equals("terrain")))LegacyMeshAttributes.register(pipeline);
    }
    /** Legacy public decoder remains useful to compiler tests. */
    public static String vertex(String nativeSource,boolean sodium) { return transformVertex(TerrainProgram.adaptVertex(nativeSource,sodium,Set.of("LumenTerrainUV")),"LumenTerrainPosition",false,null); }
    private static String transformVertex(String adapted,String position,boolean shadowPosition,String hook) {
        int versionEnd=adapted.indexOf('\n');
        String extra=UNIFORM+"#define LUMEN_SHADOW 1\n";
        if(shadowPosition)extra+="out vec3 LumenShadowPosition;\n";
        adapted=adapted.substring(0,versionEnd+1)+extra+adapted.substring(versionEnd+1);
        if(hook!=null) {
            hook=hook.replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");
            // Hook functions can reference all adapted native attributes/varyings.
            int main=adapted.lastIndexOf("void main()");adapted=adapted.substring(0,main)+hook+"\n"+adapted.substring(main);
        }
        int end=adapted.lastIndexOf('}');
        String body="vec3 lumenCasterPosition="+position+";\n";
        if(hook!=null)body+="lumenCasterPosition=LumenShadowVertex(lumenCasterPosition);\n";
        if(shadowPosition)body+="LumenShadowPosition=lumenCasterPosition;\n";
        body+="gl_Position=shadowViewProjection*vec4(lumenCasterPosition,1.0);\n";
        return adapted.substring(0,end)+body+adapted.substring(end);
    }
    public static String fragment(boolean sodium,boolean cutout) {
        return "#version 450\nin vec2 LumenTerrainUV;\nuniform sampler2D "+(sodium?"u_BlockTex":"Sampler0")+";\nvoid main(){"+(cutout?"if(texture("+(sodium?"u_BlockTex":"Sampler0")+",LumenTerrainUV).a<0.1)discard;":"")+"}\n";
    }
    private String fragment() {
        if(legacy!=null)return LegacyShaderIdentity.source(shaderKey,"fragment",()->{String source=legacy.fragmentSource();return original.getVertexShader().getPath().equals("core/text")?LegacyFontShader.decorate(source):source;});
        String result;
        if(custom!=null)result=custom.fragmentSource();
        else {
            boolean terrain=stage.equals("terrain");String uv=terrain?"LumenTerrainUV":"LumenGeometryUV",color=terrain?"LumenTerrainColor":"LumenGeometryColor";
            result="#version 450\nin vec2 "+uv+";in vec4 "+color+";uniform sampler2D "+(terrain?"LumenBlockAtlas":"LumenGeometryTexture")+";\n";
            for(int i=0;i<pack.shadow().colors().size();i++)result+="layout(location="+i+") out vec4 shadowColor"+i+";\n";
            result+="void main(){vec4 texel=texture("+(terrain?"LumenBlockAtlas":"LumenGeometryTexture")+","+uv+")*"+color+";if(texel.a<0.1)discard;";
            result+="shadowColor0="+(translucent?"vec4(mix(vec3(1.0),texel.rgb,texel.a),texel.a)":"vec4(0.0,0.0,0.0,1.0)")+";";
            for(int i=1;i<pack.shadow().colors().size();i++)result+="shadowColor"+i+"=vec4(0.0);";
            result+="}\n";
        }
        int end=result.indexOf('\n');result=result.substring(0,end+1)+"#define LUMEN_SHADOW 1\n#define LUMEN_SHADOW_TRANSLUCENT "+(translucent?1:0)+"\n"+result.substring(end+1);
        result=stage.equals("terrain")?TerrainProgram.defineFragment(result,sodium,translucent?"translucent":cutout?"cutout":"solid"):
            GeometryProgram.defines(result,stage.equals("entities")?GeometryStage.ENTITY:GeometryStage.BLOCK_ENTITY,original.getVertexShader().getPath().equals("core/block"));
        return StorageShader.decorate(PbrShader.decorate(result,pack.materials()),pack,null);
    }
    /** Fragment interface reflection; deferred so construction stays cheap enough to run ahead of compilation. */
    private Set<String> inputs(){
        if(inputs==null){
            var allowed=new HashSet<>(stage.equals("terrain")?TerrainProgram.INPUTS:GeometryProgram.INPUTS);allowed.add("LumenShadowPosition");
            inputs=LegacyShaderIdentity.inputs(shaderKey,()->com.mojang.blaze3d.vulkan.glsl.LumenTerrainReflection.inputs(
                com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(fragment(),original.getShaderDefines()),pack.shadow().colors().size(),legacy==null?allowed:legacy.inputs()));
        }
        return inputs;
    }
    private java.util.concurrent.CompletableFuture<Void> prewarm;
    /** Translates sources and starts the reflection and stage compiles on the worker pool; native vertices need reflection, so they compile later. */
    void prewarm(){
        if(prewarm!=null||compilation.valid())return;
        String nativeSource=legacy==null?null:nativeVertex();
        prewarm=ShaderBinaryCache.submit(()->{
            var cache=ShaderBinaryCache.runtime();String fragment=fragment();
            cache.prewarm("Lumen terrain interface",com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(fragment,original.getShaderDefines()),ShaderType.FRAGMENT);
            cache.prewarm(ids.get(1).toDebugFileName(),com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(fragment,pipeline.getShaderDefines()),ShaderType.FRAGMENT);
            if(nativeSource!=null)cache.prewarm(ids.get(0).toDebugFileName(),com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(legacyVertex(nativeSource),pipeline.getShaderDefines()),ShaderType.VERTEX);
        });
    }
    private String nativeVertex(){
        String nativeSource=Minecraft.getInstance().getShaderManager().getShader(original.getVertexShader(),ShaderType.VERTEX);
        if(nativeSource==null)throw new IllegalStateException("Missing native shadow vertex: "+original);
        return nativeSource;
    }
    private String legacyVertex(String nativeSource){
        return LegacyShaderIdentity.source(shaderKey,"vertex",nativeSource,()->legacy.vertexSource(nativeSource,LegacyDraw.format(original),stage.equals("terrain"),original.getVertexShader().getPath().equals("core/block")));
    }
    void compile() {
        if(compilation.valid())return;
        ShaderBinaryCache.await(prewarm); // Background translation fills the shared source memo.
        inputs(); // Validates the fragment interface for legacy programs too.
        ShaderSource source=(id,type)->{
            if(type==ShaderType.FRAGMENT)return fragment();
            String nativeSource=nativeVertex();
            boolean terrain=stage.equals("terrain");
            if(legacy!=null)return legacyVertex(nativeSource);
            var inputs=inputs();
            String adapted=terrain?TerrainProgram.adaptVertex(nativeSource,sodium,inputs):GeometryProgram.adaptVertex(nativeSource,original.getVertexShader().getPath().equals("core/block"),inputs);
            return StorageShader.decorate(transformVertex(adapted,terrain?"LumenTerrainPosition":"LumenGeometryViewPosition",inputs.contains("LumenShadowPosition"),custom==null?null:custom.vertexSource())
                .replace("#define LUMEN_SHADOW 1\n","#define LUMEN_SHADOW 1\n#define LUMEN_SHADOW_TRANSLUCENT "+(translucent?1:0)+"\n"),pack,null);
        };
        if(!RenderSystem.getDevice().precompilePipeline(pipeline,source).isValid())throw new IllegalStateException("Shadow caster compilation failed: "+stage+" "+original);
        compilation.compiled();
    }
    private final NativeCompilation compilation=new NativeCompilation();
    void retire() {if(((GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend() instanceof NativePipelineCache cache)cache.lumen$retire(pipeline,ids);}
}
