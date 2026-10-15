package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.*;
import java.util.*;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Keeps native pose transforms, projection, packed mesh attributes and draw state. */
public final class GeometryProgram {
    public static final Set<String> INPUTS = Set.of("LumenGeometryPosition", "LumenGeometryViewPosition",
            "LumenGeometryNormal", "LumenGeometryUV", "LumenGeometryColor", "LumenGeometryLight", "LumenGeometryOverlay");
    final RenderPipeline pipeline;
    final GeometryStage stage;
    final NativeShaderPack.Geometry geometry;
    private final RenderPipeline original;
    private Set<String> inputs;
    private final boolean block;
    private final boolean materials;
    private final NativeShaderPack pack;
    final LegacyDraw legacy;
    private final String shaderKey;
    /** Minecraft 26.3 folds enchantment glint into item/entity draws; Lumen replays those as a separate glint draw. */
    private final boolean fusedGlint;

    public static boolean fusedGlint(RenderPipeline original) {
        return original.getShaderDefines().flags().contains("GLINT")&&!original.getLocation().getNamespace().equals("lumen")
                &&!PipelineShaders.vertexPath(original).equals("core/glint");
    }

    public static boolean supported(RenderPipeline original) {
        // Preserve invisible depth geometry instead of running a color program
        // that may discard the fragments needed by native masking.
        var target = PipelineShaders.colorTarget(original);
        if (target == null || target.writeMask() == 0) return false;
        String vertex = PipelineShaders.vertexPath(original);
        return Set.of("core/entity","core/item","core/block","core/particle","core/sky","core/stars","core/clouds","core/rendertype_beacon_beam","core/rendertype_lightning","core/position_color","core/position_tex_color","core/position_tex","core/text","core/rendertype_end_portal","core/glint","core/rendertype_crumbling","core/rendertype_lines","core/rendertype_outline","core/leash").contains(vertex);
    }
    GeometryProgram(String generation, int index, RenderPipeline original, GeometryStage stage, NativeShaderPack pack) {
        this(generation,index,original,stage,pack,-1);
    }
    GeometryProgram(String generation,int index,RenderPipeline original,GeometryStage stage,NativeShaderPack pack,int materialId){
        this.pack = pack; this.original = original; this.stage = stage; geometry = pack.geometry().get(stage.key);
        legacy=pack.legacy()==null?null:new LegacyDraw(pack,org.enyo.lumen.client.pack.LegacyDrawPrograms.geometry(pack.legacy(),stage),geometry.outputs(),false,false,materialId,org.enyo.lumen.client.pack.LegacyDrawPrograms.renderStage(stage));
        if(legacy!=null)legacy.nativeDefines(original);
        materials = pack.materials() != null;
        block = PipelineShaders.vertexPath(original).equals("core/block");
        fusedGlint = stage == GeometryStage.GLINT && fusedGlint(original);
        shaderKey=legacy==null?generation+"/"+stage.key.toLowerCase(Locale.ROOT)+"_"+index:LegacyShaderIdentity.key(generation,"geometry/"+stage.key,original,materialId);
        String id = generation + "/" + stage.key.toLowerCase(Locale.ROOT) + "_" + index;
        Identifier vertex = Identifier.fromNamespaceAndPath("lumen", shaderKey + "/vertex");
        Identifier fragment = Identifier.fromNamespaceAndPath("lumen", shaderKey + "/fragment");
        var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("lumen", id))
                .withVertexShader(vertex).withFragmentShader(fragment)
                .withCull(original.isCull()&&!fusedGlint).withPolygonMode(original.getPolygonMode())
                .withDepthStencilState(fusedGlint?Optional.of(new DepthStencilState(CompareOp.EQUAL,false)):Optional.ofNullable(original.getDepthStencilState()))
                .withPrimitiveTopology(original.getPrimitiveTopology());
        original.getBindGroupLayouts().forEach(builder::withBindGroupLayout);
        var bindings = BindGroupLayout.builder();
        if (materials) for (String name : java.util.List.of("LumenMaterialTexture", "LumenNormalTexture", "LumenSpecularTexture")) bindings.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER);
        if (pack.shadow() != null) ShadowRenderer.samplers(pack.shadow()).forEach(name -> bindings.withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER));
        for (String name : List.of("LumenFrame", "LumenPass", "LumenCamera", "LumenWorld", "LumenShadow", "LumenEnvironment")) {
            bindings.withUniform(name, UniformType.UNIFORM_BUFFER);
        }
        if(legacy!=null)legacy.bindings(bindings,original);
        builder.withBindGroupLayout(bindings.build());
        PipelineShaders.copyDefines(original.getShaderDefines(), builder);
        var vertices = original.getVertexFormatBindings();
        for (int binding = 0; binding < vertices.size(); binding++) if (vertices.get(binding) != null) builder.withVertexBinding(binding, vertices.get(binding));
        if(legacy==null||geometry.outputs().size()<8)builder.withColorTargetState(0, fusedGlint?new ColorTargetState(BlendFunction.GLINT):PipelineShaders.colorTarget(original));
        for (int output = 0; output < geometry.outputs().size(); output++) {
            var format=GpuFormat.valueOf(pack.targets().get(geometry.outputs().get(output)).format());
            builder.withColorTargetState(output + (legacy!=null&&geometry.outputs().size()==8?0:1),legacy!=null?legacy.target(legacy.attachments.get(output),format,PipelineShaders.colorTarget(original).blendFunction()):new ColorTargetState(Optional.empty(),format,ColorTargetState.WRITE_ALL));
        }
        if(legacy!=null&&geometry.outputs().size()<8)builder.withColorTargetState(0,legacy.target(0,PipelineShaders.colorTarget(original).format(),PipelineShaders.colorTarget(original).blendFunction()));
        pipeline = TranslucentShader.build(builder);
        if(legacy!=null)legacy.registerStages(pipeline);
        if(legacy!=null&&legacy.meshNeeded(LegacyDraw.format(original),false))LegacyMeshAttributes.register(pipeline);
        GeometryHooks.remember(pipeline, original);
    }
    private String fragment() {
        if(legacy!=null)return LegacyShaderIdentity.source(shaderKey,"fragment",()->{String source=legacy.fragmentSource();return PipelineShaders.vertexPath(original).equals("core/text")?LegacyFontShader.decorate(source):source;});
        String source=defines(geometry.fragmentSource(), stage, block);
        int version=source.indexOf('\n');
        String path=PipelineShaders.vertexPath(original);
        boolean textured=fusedGlint||PipelineShaders.binds(original,"Sampler0");
        if(fusedGlint)source=source.replace("#define LumenGeometryTexture Sampler0\n","#define LumenGeometryTexture GlintSampler\n");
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
        if(inputs==null)inputs=LegacyShaderIdentity.inputs(shaderKey,()->ShaderReflection.inputs(fragment(),original.getShaderDefines(),
                geometry.outputs().size() + (legacy!=null&&geometry.outputs().size()==8?0:1), legacy==null?INPUTS:legacy.inputs()));
        return inputs;
    }
    /**
     * Compiles the whole pipeline on the shader pool, including original-pack source translation,
     * which dominates preparation for large packs. Reflection of the fragment interface runs there too.
     */
    void prewarm() {
        if(NativePipelines.current(pipeline))return;
        String nativeSource=nativeVertex();
        NativePipelines.prewarm(pipeline,()->sources(nativeSource));
    }
    private String nativeVertex(){return PipelineShaders.nativeSource(PipelineShaders.vertex(original),ShaderType.VERTEX);}
    private String legacyVertex(String nativeSource){
        if(stage==GeometryStage.SKY_BASIC||stage==GeometryStage.SKY_TEXTURED)nativeSource+="\n#define LUMEN_SKY 1\n";
        String sourceText=nativeSource;
        return LegacyShaderIdentity.source(shaderKey,"vertex",sourceText,()->legacy.vertexSource(sourceText,LegacyDraw.format(original),false,block));
    }
    /** Both stages; safe on the compile pool (pure translation plus a cached reflection compile). */
    private LumenPipelineBuilder.Sources sources(String nativeSource){
        inputs(); // Validates the fragment interface for legacy programs too.
        String vertex;
        if(legacy!=null)vertex=legacyVertex(nativeSource);
        else{
            String adapted=adaptVertex(nativeSource,block,inputs(),fusedGlint);
            if(geometry.vertexSource()==null)vertex=StorageShader.decorate(adapted,pack,null);
            else{
                String hook=geometry.vertexSource().replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");int main=adapted.lastIndexOf("void main()");
                adapted=adapted.substring(0,main)+hook+"\n"+adapted.substring(main);int end=adapted.lastIndexOf('}');
                vertex=StorageShader.decorate(adapted.substring(0,end)+"LumenGeometryPosition=LumenGeometryVertex(LumenGeometryPosition);LumenGeometryViewPosition=(ModelViewMat*vec4(LumenGeometryPosition,1)).xyz;gl_Position=ProjMat*vec4(LumenGeometryViewPosition,1);\n"+adapted.substring(end),pack,null);
            }
        }
        return new LumenPipelineBuilder.Sources(vertex,fragment(),List.of());
    }
    void compile() {
        if(NativePipelines.current(pipeline))return;
        String nativeSource=nativeVertex();
        try{NativePipelines.compile(pipeline,()->sources(nativeSource));}
        catch(RuntimeException failure){throw new IllegalStateException(stage.key + " shader compilation failed: " + original + "; inspect latest.log.",failure);}
    }
    public static String adaptVertex(String source, boolean block, Set<String> inputs) {
        return adaptVertex(source,block,inputs,false);
    }
    public static String adaptVertex(String source, boolean block, Set<String> inputs, boolean glint) {
        var main = java.util.regex.Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*\\)").matcher(source);
        if (!main.find()) throw new IllegalArgumentException("Unrecognized native geometry main.");
        // Native varyings become plain globals; 26.3 declares them with explicit locations.
        String renamed = main.replaceFirst("void lumen_native_main()")
                .replaceAll("(?:\\blayout\\s*\\([^)]*\\)\\s*)?\\b(?:flat\\s+|smooth\\s+|noperspective\\s+)?out\\s+((?:float|vec[234])\\s+\\w+\\s*;)", "$1");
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
                + "LumenGeometryUV = "+(glint?"texCoordGlint":uv?"texCoord0":"vec2(0)")+"; LumenGeometryColor = "+(glint?"vec4(1)":color?"Color"+(source.contains("ColorModulator")?"*ColorModulator":""):source.contains("ColorModulator")?"ColorModulator":source.contains("vertexColor")?"vertexColor":"vec4(1)")+";\n"
                + "LumenGeometryLight = "+(light?"clamp(lumen_geometryRawLight()/256.0, vec2(0.5/16.0), vec2(15.5/16.0))":"vec2(1)")+";\n"
                + (!source.contains("overlayColor") ? "LumenGeometryOverlay = vec4(0.0, 0.0, 0.0, 1.0);\n" : "#ifndef NO_OVERLAY\nLumenGeometryOverlay = overlayColor;\n#else\nLumenGeometryOverlay = vec4(0.0, 0.0, 0.0, 1.0);\n#endif\n")
                + "}\n";
    }
    void retire() {
        LegacyGraphicsStages.unregister(pipeline);
        NativePipelines.retire(pipeline);
    }
}
