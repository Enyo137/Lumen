package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.shaders.*;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;

/** Keeps native pose transforms, projection, packed mesh attributes and draw state. */
public final class GeometryProgram {
    public static final Set<String> INPUTS = Set.of("LumenGeometryPosition", "LumenGeometryViewPosition",
            "LumenGeometryNormal", "LumenGeometryUV", "LumenGeometryColor", "LumenGeometryLight", "LumenGeometryOverlay");
    final RenderPipeline pipeline;
    final GeometryStage stage;
    final NativeShaderPack.Geometry geometry;
    private final RenderPipeline original;
    private final List<Identifier> shaderIds;
    private Set<String> inputs;
    private final boolean block;
    private final boolean materials;
    private final NativeShaderPack pack;
    final LegacyDraw legacy;
    private final String shaderKey;

    public static boolean supported(RenderPipeline original) {
        // Preserve invisible depth geometry instead of running a color program
        // that may discard the fragments needed by native masking.
        if (original.getColorTargetState().writeMask() == 0) return false;
        return original.getVertexShader().equals(Identifier.withDefaultNamespace("core/entity"))
                || original.getVertexShader().equals(Identifier.withDefaultNamespace("core/item"))
                || Set.of("core/block","core/particle","core/sky","core/stars","core/rendertype_clouds","core/rendertype_beacon_beam","core/rendertype_lightning","core/position_color","core/position_tex_color","core/position_tex","core/text","core/rendertype_end_portal","core/glint","core/rendertype_crumbling","core/rendertype_lines","core/rendertype_outline","core/leash").contains(original.getVertexShader().getPath());
    }
    GeometryProgram(String generation, int index, RenderPipeline original, GeometryStage stage, NativeShaderPack pack) {
        this(generation,index,original,stage,pack,-1,-1);
    }
    GeometryProgram(String generation,int index,RenderPipeline original,GeometryStage stage,NativeShaderPack pack,int materialId){
        this(generation,index,original,stage,pack,materialId,-1);
    }
    GeometryProgram(String generation,int index,RenderPipeline original,GeometryStage stage,NativeShaderPack pack,int materialId,int renderStage){
        this.pack = pack; this.original = original; this.stage = stage; geometry = pack.geometry().get(stage.key);
        int resolvedStage=renderStage>=0?renderStage:org.enyo.lumen.client.pack.LegacyDrawPrograms.renderStage(stage);
        legacy=pack.legacy()==null?null:new LegacyDraw(pack,org.enyo.lumen.client.pack.LegacyDrawPrograms.geometry(pack.legacy(),stage),geometry.outputs(),false,false,materialId,resolvedStage);
        if(legacy!=null)legacy.nativeDefines(original);
        materials = pack.materials() != null;
        block = original.getVertexShader().getPath().equals("core/block");
        shaderKey=legacy==null?generation+"/"+stage.key.toLowerCase(Locale.ROOT)+"_"+index:LegacyShaderIdentity.key(generation,"geometry/"+stage.key+"/"+resolvedStage,original,materialId);
        String id = generation + "/" + stage.key.toLowerCase(Locale.ROOT) + "_" + index;
        Identifier vertex = Identifier.fromNamespaceAndPath("lumen", shaderKey + "/vertex");
        Identifier fragment = Identifier.fromNamespaceAndPath("lumen", shaderKey + "/fragment");
        shaderIds = List.of(vertex, fragment);
        var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("lumen", id))
                .withVertexShader(vertex).withFragmentShader(fragment)
                .withCull(original.isCull()).withPolygonMode(original.getPolygonMode())
                .withDepthStencilState(Optional.ofNullable(original.getDepthStencilState()))
                .withPrimitiveTopology(original.getPrimitiveTopology());
        original.getBindGroupLayouts().forEach(builder::withBindGroupLayout);
        var bindings = BindGroupLayout.builder();
        if (materials) for (String name : java.util.List.of("LumenMaterialTexture", "LumenNormalTexture", "LumenSpecularTexture")) bindings.withSampler(name);
        if (pack.shadow() != null) ShadowRenderer.samplers(pack.shadow()).forEach(bindings::withSampler);
        for (String name : List.of("LumenFrame", "LumenPass", "LumenCamera", "LumenWorld", "LumenShadow", "LumenEnvironment")) {
            bindings.withUniform(name, UniformType.UNIFORM_BUFFER);
        }
        if(legacy!=null)legacy.bindings(bindings,original);
        builder.withBindGroupLayout(bindings.build());
        original.getShaderDefines().flags().forEach(builder::withShaderDefine);
        original.getShaderDefines().values().forEach((name, value) -> builder.withShaderDefine(name, Float.parseFloat(value)));
        var vertices = original.getVertexFormatBindings();
        for (int binding = 0; binding < vertices.length; binding++) if (vertices[binding] != null) builder.withVertexBinding(binding, vertices[binding]);
        if(legacy==null||geometry.outputs().size()<8)builder.withColorTargetState(0, original.getColorTargetState());
        for (int output = 0; output < geometry.outputs().size(); output++) {
            var format=GpuFormat.valueOf(pack.targets().get(geometry.outputs().get(output)).format());
            builder.withColorTargetState(output + (legacy!=null&&geometry.outputs().size()==8?0:1),legacy!=null?legacy.target(legacy.attachments.get(output),format,original.getColorTargetState().blendFunction()):new ColorTargetState(Optional.empty(),format,ColorTargetState.WRITE_ALL));
        }
        if(legacy!=null&&geometry.outputs().size()<8)builder.withColorTargetState(0,legacy.target(0,original.getColorTargetState().format(),original.getColorTargetState().blendFunction()));
        pipeline = TranslucentShader.build(builder);
        if(legacy!=null)legacy.registerStages(pipeline);
        if(legacy!=null&&legacy.meshNeeded(LegacyDraw.format(original),false))LegacyMeshAttributes.register(pipeline);
        GeometryHooks.remember(pipeline, original);
    }
    private String fragment() {
        if(legacy!=null)return LegacyShaderIdentity.source(shaderKey,"fragment",()->{String source=legacy.fragmentSource();return original.getVertexShader().getPath().equals("core/text")?LegacyFontShader.decorate(source):source;});
        String source=defines(geometry.fragmentSource(), stage, block);
        int version=source.indexOf('\n');
        String path=original.getVertexShader().getPath();
        boolean textured=original.getBindGroupLayouts().stream().anyMatch(b->b.getSamplers().contains("Sampler0"));
        source=source.substring(0,version)+"\n#define LUMEN_GEOMETRY_TEXTURED "+(textured?1:0)+"\n#define LUMEN_GEOMETRY_PORTAL "+(path.equals("core/rendertype_end_portal")?1:0)+source.substring(version);
        return StorageShader.decorate(PbrShader.decorate(source, pack.materials()),pack,null);
    }
    public static String defines(String source, GeometryStage stage, boolean block) {
        var version = java.util.regex.Pattern.compile("(?m)^\\h*#version\\h+\\d+[^\\r\\n]*").matcher(source);
        if (!version.find()) throw new IllegalArgumentException("Geometry fragment needs a version line.");
        int end = version.end();
        return source.substring(0, end) + "\n#define LUMEN_GEOMETRY_STAGE " + stage.id
                + "\n#define LUMEN_GEOMETRY_BLOCK_ABI " + (block ? 1 : 0)
                + "\n#define LumenGeometryTexture Sampler0\n" + source.substring(end);
    }
    /** Fragment interface reflection; deferred so construction stays cheap enough to run ahead of compilation. */
    private Set<String> inputs() {
        if(inputs==null)inputs=LegacyShaderIdentity.inputs(shaderKey,()->com.mojang.blaze3d.vulkan.glsl.LumenTerrainReflection.inputs(
                com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(fragment(), original.getShaderDefines()),
                geometry.outputs().size() + (legacy!=null&&geometry.outputs().size()==8?0:1), legacy==null?INPUTS:legacy.inputs()));
        return inputs;
    }
    private java.util.concurrent.CompletableFuture<Void> prewarm;
    /**
     * Translates the sources and starts the reflection and stage compiles on the worker pool.
     * Legacy translation dominates preparation for large packs, so it leaves the render thread too.
     * The native vertex needs reflection results, so it compiles later.
     */
    void prewarm() {
        if(prewarm!=null||compilation.valid())return;
        String nativeSource=legacy==null?null:nativeVertex();
        prewarm=ShaderBinaryCache.submit(()->{
            var cache=ShaderBinaryCache.runtime();String fragment=fragment();
            cache.prewarm("Lumen terrain interface",com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(fragment,original.getShaderDefines()),ShaderType.FRAGMENT);
            cache.prewarm(shaderIds.get(1).toDebugFileName(),com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(fragment,pipeline.getShaderDefines()),ShaderType.FRAGMENT);
            if(nativeSource!=null)cache.prewarm(shaderIds.get(0).toDebugFileName(),com.mojang.blaze3d.preprocessor.GlslPreprocessor.injectDefines(legacyVertex(nativeSource),pipeline.getShaderDefines()),ShaderType.VERTEX);
        });
    }
    private String nativeVertex(){return PipelineShaders.nativeSource(original,ShaderType.VERTEX);}
    private String legacyVertex(String nativeSource){
        if(stage==GeometryStage.SKY_BASIC||stage==GeometryStage.SKY_TEXTURED)nativeSource+="\n#define LUMEN_SKY 1\n";
        String sourceText=nativeSource;
        return LegacyShaderIdentity.source(shaderKey,"vertex",sourceText,()->legacy.vertexSource(sourceText,LegacyDraw.format(original),false,block));
    }
    void compile() {
        if(compilation.valid())return;
        ShaderBinaryCache.await(prewarm); // Background translation fills the shared source memo.
        inputs(); // Validates the fragment interface for legacy programs too.
        ShaderSource source = (id, type) -> {
            if (type == ShaderType.FRAGMENT) return fragment();
            if(legacy!=null)return legacyVertex(nativeVertex());
            String nativeSource = nativeVertex();
            String adapted=adaptVertex(nativeSource,block,inputs());if(geometry.vertexSource()==null)return StorageShader.decorate(adapted,pack,null);
            String hook=geometry.vertexSource().replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");int main=adapted.lastIndexOf("void main()");
            adapted=adapted.substring(0,main)+hook+"\n"+adapted.substring(main);int end=adapted.lastIndexOf('}');
            return StorageShader.decorate(adapted.substring(0,end)+"LumenGeometryPosition=LumenGeometryVertex(LumenGeometryPosition);LumenGeometryViewPosition=(ModelViewMat*vec4(LumenGeometryPosition,1)).xyz;gl_Position=ProjMat*vec4(LumenGeometryViewPosition,1);\n"+adapted.substring(end),pack,null);
        };
        if (!RenderSystem.getDevice().precompilePipeline(pipeline, source).isValid()) {
            throw new IllegalStateException(stage.key + " shader compilation failed: " + original + "; inspect latest.log.");
        }
        compilation.compiled();
    }
    private final NativeCompilation compilation=new NativeCompilation();
    public static String adaptVertex(String source, boolean block, Set<String> inputs) {
        var main = java.util.regex.Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*\\)").matcher(source);
        if (!main.find()) throw new IllegalArgumentException("Unrecognized native geometry main.");
        String renamed = main.replaceFirst("void lumen_native_main()")
                .replaceAll("\\b(?:flat\\s+|smooth\\s+|noperspective\\s+)?out\\s+((?:float|vec[234])\\s+\\w+\\s*;)", "$1");
        String declarations = "\n";
        for (String declaration : List.of("vec3 LumenGeometryPosition", "vec3 LumenGeometryViewPosition",
                "vec3 LumenGeometryNormal", "vec2 LumenGeometryUV", "vec4 LumenGeometryColor",
                "vec2 LumenGeometryLight", "vec4 LumenGeometryOverlay")) {
            String name = declaration.substring(declaration.indexOf(' ') + 1);
            declarations += (inputs.contains(name) ? "out " : "") + declaration + ";\n";
        }
        boolean position=source.contains("in vec3 Position"),normal=source.contains("in vec3 Normal"),uv=source.contains("texCoord0"),light=source.contains("UV2"),color=source.contains("in vec4 Color");
        String rawLight="\nvec2 lumen_geometryRawLight(){\n#if defined(NO_LIGHTMAP) || defined(IS_GUI) || defined(IS_SEE_THROUGH)\nreturn vec2(240);\n#else\nreturn "+(light?"vec2(UV2)":"vec2(240)")+";\n#endif\n}\n";
        return renamed + declarations + rawLight+"\nvoid main() {\n lumen_native_main();\n"
                + "LumenGeometryPosition = " + (block ? "Position + ModelOffset" : position?"Position":"(inverse(ProjMat*ModelViewMat)*gl_Position).xyz") + ";\n"
                + "LumenGeometryViewPosition = (ModelViewMat * vec4(LumenGeometryPosition, 1.0)).xyz;\n"
                + "LumenGeometryNormal = " + (!normal ? "vec3(0.0)" : "normalize(mat3(ModelViewMat) * Normal)") + ";\n"
                + "LumenGeometryUV = "+(uv?"texCoord0":"vec2(0)")+"; LumenGeometryColor = "+(color?"Color"+(source.contains("ColorModulator")?"*ColorModulator":""):source.contains("ColorModulator")?"ColorModulator":source.contains("vertexColor")?"vertexColor":"vec4(1)")+";\n"
                + "LumenGeometryLight = "+(light?"clamp(lumen_geometryRawLight()/256.0, vec2(0.5/16.0), vec2(15.5/16.0))":"vec2(1)")+";\n"
                + (!source.contains("overlayColor") ? "LumenGeometryOverlay = vec4(0.0, 0.0, 0.0, 1.0);\n" : "#ifndef NO_OVERLAY\nLumenGeometryOverlay = overlayColor;\n#else\nLumenGeometryOverlay = vec4(0.0, 0.0, 0.0, 1.0);\n#endif\n")
                + "}\n";
    }
    void retire() {
        var device = RenderSystem.tryGetDevice();
        if (device != null && ((GpuDeviceAccessor)device).lumen$getBackend() instanceof NativePipelineCache cache) cache.lumen$retire(pipeline, shaderIds);
    }
}
