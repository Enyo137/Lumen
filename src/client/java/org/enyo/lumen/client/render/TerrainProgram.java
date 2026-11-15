package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Retains the renderer's complete vertex/binding ABI and its native geometry transform. */
public final class TerrainProgram {
    public static final java.util.Set<String> INPUTS = java.util.Set.of("LumenTerrainPosition", "LumenTerrainUV", "LumenTerrainColor", "LumenTerrainLight", "LumenTerrainFlags");
    public final RenderPipeline pipeline;
    private final RenderPipeline original;
    private final NativeShaderPack.Terrain terrain;
    private final boolean enabled;
    private final boolean sodium;
    private final String layer;
    private final java.util.Set<String> fragmentInputs;
    private final boolean materials;
    private final NativeShaderPack pack;
    private final boolean dedicated;
    private final boolean surface;
    private final int surfaceLayer;
    final LegacyDraw legacy;

    /** The chunk layer a native terrain pipeline draws: solid, cutout or translucent. */
    static String layer(RenderPipeline original) {
        String path = original.getLocation().getPath().replace("_multidraw", "");
        return path.endsWith("translucent_terrain") ? "translucent" : path.endsWith("cutout_terrain") ? "cutout" : "solid";
    }
    /** Whether the pack replaces this layer; other layers keep drawing natively into the main target. */
    static boolean replaces(NativeShaderPack pack, RenderPipeline original) {
        String layer = layer(original);
        return pack.legacy() != null || pack.terrain().layers().contains(layer) || layer.equals("translucent") && pack.translucent() != null;
    }
    TerrainProgram(String generation, int index, RenderPipeline original, NativeShaderPack pack) {
        this.pack = pack; this.original = original;
        materials = pack.materials() != null;
        sodium = original.getLocation().getNamespace().equals("sodium");
        layer = layer(original);
        dedicated=layer.equals("translucent")&&pack.translucent()!=null;
        surface=dedicated&&TranslucentHooks.surface();
        surfaceLayer=surface?TranslucentHooks.layer():0;
        var selected=dedicated?(surface?pack.translucent().surface():pack.translucent().accumulation()):null;
        var selectedTerrain=dedicated?new NativeShaderPack.Terrain(selected.fragmentSource(),selected.outputs(),java.util.Set.of("translucent"),selected.vertexSource()==null?pack.translucent().accumulation().vertexSource():selected.vertexSource()):pack.terrain();
        if(pack.legacy()!=null)try{
            selectedTerrain=new NativeShaderPack.Terrain(selectedTerrain.fragmentSource(),org.enyo.lumen.client.pack.LegacyDrawPrograms.terrainOutputs(pack.legacy(),layer.equals("translucent")),selectedTerrain.layers(),selectedTerrain.vertexSource());
        }catch(java.io.IOException e){throw new IllegalArgumentException(e);}
        terrain=selectedTerrain;
        legacy=pack.legacy()==null?null:new LegacyDraw(pack,org.enyo.lumen.client.pack.LegacyDrawPrograms.select(pack.legacy(),layer.equals("translucent")?"gbuffers_water":layer.equals("cutout")?"gbuffers_terrain_cutout":"gbuffers_terrain_solid"),terrain.outputs(),sodium,false,-1,layer.equals("translucent")?17:layer.equals("cutout")?10:8);
        if(legacy!=null)legacy.nativeDefines(original);
        if (!sodium && !Identifier.withDefaultNamespace("core/terrain").equals(PipelineShaders.vertex(original))) {
            throw new IllegalStateException("Unsupported terrain vertex ABI: " + original.getLocation());
        }
        enabled = terrain.layers().contains(layer);
        fragmentInputs = enabled ? ShaderReflection.inputs(fragment(), original.getShaderDefines(),
                terrain.outputs().size() + (legacy!=null&&terrain.outputs().size()==8?0:1),legacy==null?INPUTS:legacy.inputs()) : java.util.Set.of();
        String id = generation + "/terrain_" + index + (surface?"_surface_"+TranslucentHooks.layer():"");
        Identifier vertex = Identifier.fromNamespaceAndPath("lumen", id + "/vertex");
        Identifier fragment = Identifier.fromNamespaceAndPath("lumen", id + "/fragment");
        // Sodium installs its push-constant range by pipeline namespace. Keep that
        // namespace for cloned Sodium pipelines; shaders still have unique Lumen IDs.
        var builder = RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath(sodium ? "sodium" : "lumen", id))
                .withVertexShader(vertex).withFragmentShader(fragment)
                .withCull(original.isCull()).withPolygonMode(original.getPolygonMode())
                .withDepthStencilState(Optional.ofNullable(original.getDepthStencilState()))
                .withPrimitiveTopology(original.getPrimitiveTopology());
        if(dedicated)builder.withDepthStencilState(Optional.of(new com.mojang.renderpearl.api.pipeline.DepthStencilState(com.mojang.renderpearl.api.pipeline.CompareOp.GREATER_THAN_OR_EQUAL,surface)));
        original.getBindGroupLayouts().forEach(builder::withBindGroupLayout);
        var lumenBindings = com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder();
        if (materials) for (String name : java.util.List.of("LumenMaterialTexture", "LumenNormalTexture", "LumenSpecularTexture")) lumenBindings.withUniform(name, com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER);
        if (pack.shadow() != null) ShadowRenderer.samplers(pack.shadow()).forEach(name -> lumenBindings.withUniform(name, com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER));
        if(dedicated) {lumenBindings.withUniform("LumenOpaqueColor",com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER);lumenBindings.withUniform("LumenOpaqueDepth",com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER);}
        if(surface)lumenBindings.withUniform("LumenPreviousTranslucentDepth",com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER);
        for (String name : List.of("LumenFrame", "LumenPass", "LumenCamera", "LumenWorld", "LumenShadow", "LumenEnvironment")) {
            lumenBindings.withUniform(name, com.mojang.renderpearl.api.pipeline.UniformType.UNIFORM_BUFFER);
        }
        if(legacy!=null)legacy.bindings(lumenBindings,original);
        builder.withBindGroupLayout(lumenBindings.build());
        PipelineShaders.copyDefines(original.getShaderDefines(), builder);
        var bindings = original.getVertexFormatBindings();
        for (int binding = 0; binding < bindings.size(); binding++) if (bindings.get(binding) != null) builder.withVertexBinding(binding, bindings.get(binding));
        if(legacy==null||terrain.outputs().size()<8)builder.withColorTargetState(0,dedicated&&(surface||!pack.translucent().sceneWrite())
                ?new ColorTargetState(Optional.empty(),PipelineShaders.colorTarget(original).format(),0):PipelineShaders.colorTarget(original));
        for (int output = 0; output < terrain.outputs().size(); output++) {
            var format=GpuFormat.valueOf(pack.targets().get(terrain.outputs().get(output)).format());
            builder.withColorTargetState(output + (legacy!=null&&terrain.outputs().size()==8?0:1),legacy!=null?legacy.target(legacy.attachments.get(output),format,PipelineShaders.colorTarget(original).blendFunction()):new ColorTargetState(dedicated&&!surface?TranslucentShader.blend(pack.translucent().blends().get(terrain.outputs().get(output))):Optional.empty(),format,enabled?ColorTargetState.WRITE_ALL:0));
        }
        if(legacy!=null&&terrain.outputs().size()<8)builder.withColorTargetState(0,legacy.target(0,PipelineShaders.colorTarget(original).format(),PipelineShaders.colorTarget(original).blendFunction()));
        pipeline = dedicated||legacy!=null?TranslucentShader.build(builder):builder.build();
        if(legacy!=null)legacy.registerStages(pipeline);
        if(legacy!=null)LegacyMeshAttributes.register(pipeline);
    }

    void prewarm() {
        if(NativePipelines.current(pipeline))return;
        String vertex=nativeShader(ShaderType.VERTEX),fragment=enabled?null:nativeShader(ShaderType.FRAGMENT);
        NativePipelines.prewarm(pipeline,()->sources(vertex,fragment));
    }
    void compile() {
        if(NativePipelines.current(pipeline))return;
        String vertex=nativeShader(ShaderType.VERTEX),fragment=legacy==null&&!enabled?nativeShader(ShaderType.FRAGMENT):null;
        try{NativePipelines.compile(pipeline,()->sources(vertex,fragment));}
        catch(RuntimeException failure){throw new IllegalStateException("Terrain shader compilation failed: " + original + "; inspect latest.log.",failure);}
    }
    private String nativeShader(ShaderType type){
        return PipelineShaders.nativeSource(original,type);
    }
    /** Both stages; pure translation, safe on the compile pool. */
    private LumenPipelineBuilder.Sources sources(String nativeVertex,String nativeFragment){
        if(legacy!=null)return new LumenPipelineBuilder.Sources(legacy.vertexSource(nativeVertex,LegacyDraw.format(original),true,false),fragment(),List.of());
        if(!enabled)return new LumenPipelineBuilder.Sources(nativeVertex,nativeFragment,List.of());
        String vertex=StorageShader.decorate(deform(adaptVertex(nativeVertex, sodium, fragmentInputs),terrain.vertexSource(),sodium),pack,null);
        if(sodium)vertex=VegetationCulling.legacyVertex(vertex,false,false);
        return new LumenPipelineBuilder.Sources(vertex,fragment(),List.of());
    }

    private String fragment() {
        if(legacy!=null)return legacy.fragmentSource();
        String source=defineFragment(terrain.fragmentSource(),sodium,layer);
        if(dedicated)source=TranslucentShader.decorate(source,surface);
        if(surfaceLayer>0) {
            int version=source.indexOf('\n');source=source.substring(0,version+1)+"uniform sampler2D LumenPreviousTranslucentDepth;\n"+source.substring(version+1);
            source=source.replaceFirst("void\\s+main\\s*\\(\\s*\\)\\s*\\{","void main(){if(gl_FragCoord.z>=texelFetch(LumenPreviousTranslucentDepth,ivec2(gl_FragCoord.xy),0).r-1e-7)discard;");
        }
        return StorageShader.decorate(PbrShader.decorate(source,pack.materials()),pack,null);
    }

    public static String defineFragment(String source, boolean sodium, String layer) {
        var version = java.util.regex.Pattern.compile("(?m)^\\h*#version\\h+\\d+[^\\r\\n]*").matcher(source);
        if (!version.find()) throw new IllegalArgumentException("Terrain fragment needs a version line.");
        int end = version.end();
        return source.substring(0, end) + "\n#define LumenBlockAtlas " + (sodium ? "u_BlockTex" : "Sampler0")
                + "\n#define LumenLightmap " + (sodium ? "u_LightTex" : "Sampler2")
                + "\n#define LUMEN_LAYER_TRANSLUCENT " + (layer.equals("translucent") ? "1" : "0")
                + "\n#define LUMEN_LAYER_CUTOUT " + (layer.equals("cutout") ? "1" : "0") + "\n" + source.substring(end);
    }

    /** Original shaders are read from the live resource manager, never redistributed. */
    public static String adaptVertex(String source, boolean sodium) {
        return adaptVertex(source, sodium, INPUTS);
    }

    public static String adaptVertex(String source, boolean sodium, java.util.Set<String> fragmentInputs) {
        if(sodium)source=VegetationCulling.withoutNativeRejection(source);
        var main = java.util.regex.Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*\\)").matcher(source);
        if (!main.find()) throw new IllegalStateException("Unrecognized native terrain main function.");
        String renamed = main.replaceFirst("void lumen_native_main()");
        // Minecraft's SPIR-V linker compacts fragment input locations. Native
        // varyings unused by the replacement fragment must therefore become
        // ordinary globals, leaving one exact shared interface in both stages.
        renamed = renamed.replaceAll("(?m)^(\\s*)(?:layout\\s*\\([^)]*\\)\\s*)?(?:flat\\s+|smooth\\s+|noperspective\\s+)?out\\s+((?:float|vec[234])\\s+\\w+\\s*;)", "$1$2");
        String data = sodium ? """
                LumenTerrainPosition = _vert_position + u_RegionOffset + vec3((uvec3(_draw_id) >> uvec3(5u,0u,2u)) & uvec3(7u,3u,7u)) * 16.0""" + sodiumCameraOffset(source) + """
                ;
                LumenTerrainUV = _vert_tex_diffuse_coord + _vert_tex_diffuse_coord_bias * u_TexCoordShrink;
                LumenTerrainColor = _vert_color;
                LumenTerrainLight = _vert_tex_light_coord;
                LumenTerrainFlags = _material_params & 7u;
                """ : """
                LumenTerrainPosition = Position + vec3(ChunkPosition - CameraBlockPos) + CameraOffset;
                LumenTerrainUV = UV0;
                LumenTerrainColor = Color;
                LumenTerrainLight = clamp(vec2(UV2) / 256.0, vec2(0.5/16.0), vec2(15.5/16.0));
                LumenTerrainFlags = 0u;
                """;
        String declarations = "\n";
        for (String declaration : List.of("vec3 LumenTerrainPosition", "vec2 LumenTerrainUV", "vec4 LumenTerrainColor", "vec2 LumenTerrainLight", "uint LumenTerrainFlags")) {
            String name = declaration.substring(declaration.indexOf(' ') + 1);
            declarations += (fragmentInputs.contains(name) ? (name.equals("LumenTerrainFlags") ? "flat out " : "out ") : "") + declaration + ";\n";
        }
        return renamed + declarations + """
                void main() {
                    lumen_native_main();
                """ + data + "\n}\n";
    }
    /**
     * Sodium 0.9.3 moved the camera's sub-block offset out of u_RegionOffset into u_CameraOffset,
     * which its vertex shader subtracts; 0.9.2 has no such uniform. Camera-relative positions must
     * subtract it too, or everything Lumen derives from them shifts by up to a block.
     */
    public static String sodiumCameraOffset(String nativeVertex) {
        return nativeVertex.contains("u_CameraOffset") ? " - u_CameraOffset" : "";
    }
    public static String deform(String source,String hook,boolean sodium) {
        if(hook==null)return source;
        hook=hook.replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");int main=source.lastIndexOf("void main()");
        source=source.substring(0,main)+hook+"\n"+source.substring(main);int end=source.lastIndexOf('}');
        String transform=sodium?"u_ProjectionMatrix*u_ModelViewMatrix":"ProjMat*ModelViewMat";
        return source.substring(0,end)+"vec3 lumenOldPosition=LumenTerrainPosition;\nLumenTerrainPosition=LumenTerrainVertex(lumenOldPosition);\ngl_Position+="+transform+"*vec4(LumenTerrainPosition-lumenOldPosition,0.0);\n"+source.substring(end);
    }

    void retire() {
        LegacyGraphicsStages.unregister(pipeline);
        NativePipelines.retire(pipeline);
    }
}
