package org.enyo.lumen.client.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import org.enyo.lumen.client.pack.*;

/** Runs the original vertex main after native decoding, preserving waving and shadow distortion. */
public final class LegacyGeometryAdapter {
    private LegacyGeometryAdapter(){}
    /** Pose-transformed entity, block-entity, hand and particle vertices keep the original main. */
    public static String geometryVertex(String nativeSource,LegacyShaderCompiler.Program vertex,LegacyShaderCompiler.Program fragment,
            VertexFormat format,boolean block,boolean shadow,int materialId,LegacyExpressions expressions,Map<String,String> uniforms)throws IOException{
        var aliases=new HashMap<>(uniforms);
        if("lumen_legacyEntityOverlay".equals(aliases.get("entityColor")))aliases.put("entityColor","vec4(LumenGeometryOverlay.rgb,1.0-LumenGeometryOverlay.a)");
        String modelView=shadow?"(lumenLegacyExtras.shadowView*ModelViewMat)":"(inverse(lumenLegacyCamera.projection)*ProjMat*ModelViewMat)";
        String projection=shadow?"lumenLegacyExtras.shadowProjection":"lumen_legacyProjection(lumenLegacyCamera.projection)";
        aliases.put("lumen_gl_ModelViewMatrix",modelView);aliases.put("lumen_gl_ProjectionMatrix",projection);
        aliases.put("lumen_gl_ModelViewProjectionMatrix","("+projection+"*"+modelView+")");
        aliases.put("lumen_gl_NormalMatrix","transpose(inverse(mat3("+modelView+")))");
        aliases.put("modelViewMatrix",modelView);aliases.put("projectionMatrix",projection);
        String original=LegacyPostPrograms.bridge(vertex,true,expressions,aliases,false).replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");
        original=isolateNativeConstants(original,nativeSource);
        original=original.replaceAll("\\bin\\s+(?:vec4|vec3)\\s+lumen_legacy(?:Vertex|Color|Normal|UV|Light)\\s*;","");
        original=original.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)","void lumen_original_main()");
        original=original.replaceAll("\\bout\\s+gl_PerVertex\\s*\\{\\s*vec4\\s+gl_Position\\s*;\\s*\\}\\s*;","");
        var attributes=new StringBuilder();var setup=new StringBuilder("lumen_decode_main();\n");
        boolean normal=format.getElements().stream().anyMatch(element->element.name().equals("Normal"));
        boolean uv=format.getElements().stream().anyMatch(element->element.name().equals("UV0"));
        boolean normalUsed=Pattern.compile("\\blumen_legacyNormal\\b").matcher(vertex.source()).results().count()>1;
        boolean cloud=nativeSource.contains("CloudFaces")&&nativeSource.contains("CloudInfo");
        boolean sky=nativeSource.contains("#define LUMEN_SKY 1");
        boolean quad=vertex.attributes().keySet().stream().anyMatch(name->Set.of("mc_midTexCoord","at_tangent","at_midBlock").contains(name))||(!normal&&normalUsed&&!cloud&&!sky);
        if(quad&&!cloud&&format.getElements().stream().noneMatch(element->element.name().equals("Position")))throw new IOException("Original quad attributes require a position mesh; procedural layouts need their own decoder");
        if(quad)setup.append("LumenQuadAttributes q=lumen_quadAttributes();\n");
        for(var attribute:new TreeMap<>(vertex.attributes()).entrySet()){
            String name=attribute.getKey(),type=attribute.getValue();
            original=original.replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+"+Pattern.quote(type)+"\\s+"+Pattern.quote(name)+"\\s*;","");
            attributes.append(type).append(' ').append(name).append(';');
            String value=switch(name){
                case "mc_Entity"->"vec4("+(materialId==LegacyDrawInputs.DYNAMIC?LegacyDrawInputs.ID:Integer.toString(materialId))+",0,0,0)";
                case "mc_midTexCoord"->type.equals("vec4")?"vec4(q.midUV,0,1)":type.equals("vec3")?"vec3(q.midUV,0)":"q.midUV";
                case "at_tangent"->"q.tangent";
                case "at_midBlock"->type.equals("vec4")?"vec4((floor(q.center-q.normal*0.001)+0.5-"+(cloud?"lumen_cloudVertex()":"Position")+")*64.0,0)":"(floor(q.center-q.normal*0.001)+0.5-"+(cloud?"lumen_cloudVertex()":"Position")+")*64.0";
                // Iris leaves generic attributes without a provider at OpenGL's
                // default value. Camera movement remains in the frame matrices.
                default->type.equals("vec4")?"vec4(0,0,0,1)":type+"(0)";
            };
            setup.append(name).append('=').append(type).append('(').append(value).append(");\n");
        }
        boolean light=format.getElements().stream().anyMatch(element->element.name().equals("UV2"));
        setup.append("lumen_legacyVertex=vec4(LumenGeometryPosition,1);lumen_legacyColor=LumenGeometryColor;")
            .append("lumen_legacyUV=vec4(").append(uv?"UV0":"vec2(0)").append(",0,1);lumen_legacyLight=")
            .append(light?"vec4(lumen_geometryRawLight(),0,1)":"vec4(240,240,0,1)").append(';')
            .append("lumen_legacyNormal=").append(normal?"Normal":quad?"q.normal":"vec3(0,1,0)").append(';');
        if(cloud)setup.append("""
            int cloudIndex=(gl_VertexIndex/4)*3;int cloudFlags=texelFetch(CloudFaces,cloudIndex+2).r;int cloudDir=cloudFlags&7;
            int cloudX=(texelFetch(CloudFaces,cloudIndex).r<<1)|((cloudFlags&128)>>7);
            int cloudZ=(texelFetch(CloudFaces,cloudIndex+1).r<<1)|((cloudFlags&64)>>6);
            bool cloudInside=(cloudFlags&16)!=0;
            lumen_legacyVertex=vec4(lumen_cloudCorner(cloudDir*4+(cloudInside?3-(gl_VertexIndex%4):gl_VertexIndex%4))*CellSize+vec3(cloudX,0,cloudZ)*CellSize+CloudOffset,1);
            lumen_legacyNormal=(cloudDir==0?vec3(0,-1,0):cloudDir==1?vec3(0,1,0):cloudDir==2?vec3(0,0,-1):cloudDir==3?vec3(0,0,1):cloudDir==4?vec3(-1,0,0):vec3(1,0,0))*(cloudInside?-1.0:1.0);
            """);
        String decoded=GeometryProgram.adaptVertex(nativeSource,block,Set.of()).replaceFirst("(?m)^\\h*#version[^\\r\\n]*","#version 450").replaceFirst("void main\\(\\)","void lumen_decode_main()");
        decoded=isolateNativeVaryings(decoded,nativeSource,original);
        return decoded+"\n"+(cloud?CLOUD_CORNERS:"")+(quad?(cloud?CLOUD_ATTRIBUTES:LegacyMeshAttributes.source(format,false,vertex.attributes().containsKey("at_tangent"),vertex.attributes().containsKey("mc_midTexCoord"),vertex.attributes().containsKey("at_midBlock"))):"")+
            "\nvec4 lumen_legacyVertex,lumen_legacyColor,lumen_legacyUV,lumen_legacyLight;vec3 lumen_legacyNormal;\n"+
            attributes+pruneVaryings(original,fragment.source())+"\nvoid main(){"+setup+"lumen_original_main();gl_Position.z="+
            (shadow?"(gl_Position.w+gl_Position.z)":"(gl_Position.w-gl_Position.z)")+"*0.5;}\n";
    }
    /**
     * Unit-cube corners of each cloud face (bottom, top, north, south, west, east; four each), the same
     * order as vanilla's cloud shader. Lumen carries its own copy: 26.2's rendertype_clouds.vsh holds a
     * vertices[] array while 26.3's clouds.vsh replaced it with a vertex(int) function, so neither name
     * can be relied on.
     */
    private static final String CLOUD_CORNERS="""
        const vec3 lumen_cloudCorners[24]=vec3[24](
            vec3(1,0,0),vec3(1,0,1),vec3(0,0,1),vec3(0,0,0), vec3(0,1,0),vec3(0,1,1),vec3(1,1,1),vec3(1,1,0),
            vec3(0,0,0),vec3(0,1,0),vec3(1,1,0),vec3(1,0,0), vec3(1,0,1),vec3(1,1,1),vec3(0,1,1),vec3(0,0,1),
            vec3(0,0,1),vec3(0,1,1),vec3(0,1,0),vec3(0,0,0), vec3(1,0,0),vec3(1,1,0),vec3(1,1,1),vec3(1,0,1));
        vec3 lumen_cloudCorner(int index){return lumen_cloudCorners[index];}
        """;
    private static final String CLOUD_ATTRIBUTES="""
        struct LumenQuadAttributes {vec3 normal;vec4 tangent;vec2 midUV;vec3 center;};
        vec3 lumen_cloudVertex(){
            int i=(gl_VertexIndex/4)*3,f=texelFetch(CloudFaces,i+2).r,d=f&7;
            int x=(texelFetch(CloudFaces,i).r<<1)|((f&128)>>7),z=(texelFetch(CloudFaces,i+1).r<<1)|((f&64)>>6);
            return lumen_cloudCorner(d*4+((f&16)!=0?3-(gl_VertexIndex%4):gl_VertexIndex%4))*CellSize+vec3(x,0,z)*CellSize+CloudOffset;
        }
        LumenQuadAttributes lumen_quadAttributes(){
            int i=(gl_VertexIndex/4)*3,f=texelFetch(CloudFaces,i+2).r,d=f&7;
            int x=(texelFetch(CloudFaces,i).r<<1)|((f&128)>>7),z=(texelFetch(CloudFaces,i+1).r<<1)|((f&64)>>6);
            vec3 n=d==0?vec3(0,-1,0):d==1?vec3(0,1,0):d==2?vec3(0,0,-1):d==3?vec3(0,0,1):d==4?vec3(-1,0,0):vec3(1,0,0);
            if((f&16)!=0)n=-n;
            vec3 t=normalize(cross(abs(n.y)<0.9?vec3(0,1,0):vec3(1,0,0),n));
            vec3 center=(lumen_cloudCorner(d*4)+lumen_cloudCorner(d*4+1)+lumen_cloudCorner(d*4+2)+lumen_cloudCorner(d*4+3))*0.25*CellSize+vec3(x,0,z)*CellSize+CloudOffset;
            return LumenQuadAttributes(n,vec4(t,1),vec2(0),center);
        }
        """;
    /** Original DRAWBUFFERS refer to logical buffers; native attachment zero is presentation color. */
    public static String fragment(LegacyShaderCompiler.Program fragment,LegacyExpressions expressions,Map<String,String> uniforms,
            List<Integer> attachments,boolean shadow)throws IOException{
        String source=LegacyPostPrograms.bridge(fragment,false,expressions,uniforms,false);
        boolean writesDepth=!shadow&&Pattern.compile("\\bgl_FragDepth\\s*(?:[+\\-*/]?=(?!=)|\\+\\+|--)|(?:\\+\\+|--)\\s*gl_FragDepth\\b").matcher(source).find();
        if(writesDepth){
            var qualifier=Pattern.compile("layout\\s*\\(\\s*depth_(greater|less)\\s*\\)").matcher(source);var converted=new StringBuffer();
            while(qualifier.find())qualifier.appendReplacement(converted,"layout(depth_"+(qualifier.group(1).equals("greater")?"less":"greater")+")");
            qualifier.appendTail(converted);source=converted.toString();
        }
        if(!shadow)source=source.replaceAll("\\bgl_FragCoord\\b","vec4(gl_FragCoord.xy,1.0-gl_FragCoord.z,gl_FragCoord.w)");
        if(new HashSet<>(attachments).size()!=attachments.size())throw new IOException("Duplicate geometry attachments");
        if(attachments.size()>8)throw new IOException("Too many geometry attachments");
        boolean sceneOutput=!shadow&&attachments.size()<8;
        var outputs=Pattern.compile("layout\\s*\\(location\\s*=\\s*(\\d+)\\)\\s*out\\s+([iu]?vec4)\\s+(lumen_legacyOutput\\d+)\\s*;").matcher(source);
        var result=new StringBuffer();String presentation=null;var used=new HashSet<Integer>();
        while(outputs.find()){
            int index=Integer.parseInt(outputs.group(1));
            // OpenGL routes outputs beyond the active draw-buffer list to GL_NONE.
            // Keep a private variable so reads and writes in the authored program still work.
            if(index>=fragment.drawBuffers().size()){
                outputs.appendReplacement(result,outputs.group(2)+" "+outputs.group(3)+";");
                continue;
            }
            int buffer=fragment.drawBuffers().get(index),location=attachments.indexOf(buffer);
            if(location<0)throw new IOException("Missing geometry attachment colortex"+buffer);
            used.add(location);
            if(buffer==0)presentation=outputs.group(2).equals("vec4")?outputs.group(3):"vec4("+outputs.group(3)+")";
            outputs.appendReplacement(result,java.util.regex.Matcher.quoteReplacement("layout(location="+(location+(sceneOutput?1:0))+") out "+outputs.group(2)+" "+outputs.group(3)+";"));
        }outputs.appendTail(result);source=result.toString();
        source=source.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)","void lumen_original_main()");
        var initialization=new StringBuilder();
        if(writesDepth)initialization.append("gl_FragDepth=1.0-gl_FragCoord.z;");
        // Native reflection requires consecutive locations. Pipelines must mask writes to these unused targets.
        for(int i=0;i<attachments.size();i++)if(!used.contains(i)){
            String name="lumen_legacyUnused"+i;
            source+="\nlayout(location="+(i+(sceneOutput?1:0))+") out vec4 "+name+";\n";
            initialization.append(name).append("=vec4(0);");
        }
        if(sceneOutput)source+="\nlayout(location=0) out vec4 lumen_legacySceneColor;\n";
        source+="\nvoid main(){"+initialization+"lumen_original_main();"+(writesDepth?"gl_FragDepth=1.0-clamp(gl_FragDepth,0.0,1.0);":"")+(sceneOutput?"lumen_legacySceneColor="+(presentation==null?"vec4(0)":presentation)+";":"")+"}\n";
        return source;
    }
    public static String terrainVertex(String nativeSource,LegacyShaderCompiler.Program vertex,LegacyShaderCompiler.Program fragment,
            VertexFormat format,boolean sodium,boolean shadow,LegacyExpressions expressions,Map<String,String> uniforms,String materialLookup)throws IOException{
        var aliases=new HashMap<>(uniforms);
        String modelView=shadow?uniforms.getOrDefault("shadowModelView","lumenLegacyExtras.shadowView"):
            "(inverse(lumenLegacyCamera.projection)*"+(sodium?"u_ProjectionMatrix*u_ModelViewMatrix":"ProjMat*ModelViewMat")+")";
        String projection=shadow?uniforms.getOrDefault("shadowProjection","lumenLegacyExtras.shadowProjection"):"lumen_legacyProjection(lumenLegacyCamera.projection)";
        // The live chunk draw owns the exact view transform, including native/Sodium state.
        if(!shadow){aliases.put("gbufferModelView",modelView);aliases.put("gbufferModelViewInverse","inverse("+modelView+")");aliases.put("gbufferProjection",projection);aliases.put("gbufferProjectionInverse","inverse("+projection+")");}
        aliases.put("lumen_gl_ModelViewMatrix",modelView);aliases.put("lumen_gl_ProjectionMatrix",projection);
        aliases.put("lumen_gl_ModelViewProjectionMatrix","("+projection+"*"+modelView+")");aliases.put("lumen_gl_NormalMatrix","transpose(inverse(mat3("+modelView+")))");
        aliases.put("modelViewMatrix",modelView);aliases.put("projectionMatrix",projection);
        String original=LegacyPostPrograms.bridge(vertex,true,expressions,aliases,false).replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");
        original=isolateNativeConstants(original,nativeSource);
        original=original.replaceAll("\\bin\\s+(?:vec4|vec3)\\s+lumen_legacy(?:Vertex|Color|Normal|UV|Light)\\s*;","");
        original=original.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)","void lumen_original_main()");
        original=original.replaceAll("\\bout\\s+gl_PerVertex\\s*\\{\\s*vec4\\s+gl_Position\\s*;\\s*\\}\\s*;","");
        var attributes=new StringBuilder();
        for(var attribute:new TreeMap<>(vertex.attributes()).entrySet()){
            String name=attribute.getKey();
            original=original.replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+"+Pattern.quote(attribute.getValue())+"\\s+"+Pattern.quote(name)+"\\s*;","");
            attributes.append(attribute.getValue()).append(' ').append(name);
            if(!Set.of("mc_Entity","mc_midTexCoord","at_tangent","at_midBlock").contains(name))attributes.append('=').append(attribute.getValue()).append(attribute.getValue().equals("vec4")?"(0,0,0,1)":"(0)");
            attributes.append(';');
        }
        if(vertex.attributes().containsKey("mc_Entity")&&materialLookup==null)throw new IOException("Original terrain material IDs require a blockstate classifier");
        if(materialLookup!=null&&!materialLookup.contains("int lumen_originalFluidMaterial("))materialLookup+="\nint lumen_originalFluidMaterial(vec3 p){return lumen_originalMaterial(p);}\n";
        original=pruneVaryings(original,fragment.source());
        String decoded=TerrainProgram.adaptVertex(nativeSource,sodium,Set.of()).replaceFirst("(?m)^\\h*#version[^\\r\\n]*","#version 450").replaceFirst("void main\\(\\)","void lumen_decode_main()");
        decoded=isolateNativeVaryings(decoded,nativeSource,original);
        if(sodium)decoded=LegacyMeshAttributes.drawParameters(LegacyMeshAttributes.sodiumPushConstant(decoded));
        boolean centerNeeded=materialLookup!=null||vertex.attributes().containsKey("at_midBlock");
        String mesh=LegacyMeshAttributes.source(format,sodium,vertex.attributes().containsKey("at_tangent"),true,centerNeeded);
        String raw=sodium?"_vert_position":"Position";
        var setup=new StringBuilder("lumen_decode_main();LumenQuadAttributes q=lumen_quadAttributes();\n");
        setup.append("bool lumen_fluid=lumen_originalFluidUV(q.midUV);\n");
        setup.append("lumen_legacyVertex=vec4(LumenTerrainPosition,1);lumen_legacyColor=LumenTerrainColor;lumen_legacyUV=vec4(LumenTerrainUV,0,1);lumen_legacyLight=").append(sodium?"vec4(_vert_tex_light_coord*256.0,0,1)":"vec4(vec2(UV2&ivec2(255)),0,1)").append(";lumen_legacyNormal=q.normal;\n");
        String center="(LumenTerrainPosition+q.center-"+raw+")";
        String blockCenter="(floor("+center+"+fract(lumenLegacyCamera.cameraPositionLow.xyz)-q.normal*0.001)+0.5-fract(lumenLegacyCamera.cameraPositionLow.xyz))";
        if(centerNeeded)setup.append("vec3 lumen_originalCenter=").append(blockCenter).append(";\n");
        if(materialLookup!=null&&materialLookup.contains("bool lumen_originalKelp(")){
            // Source-water surfaces stop at 8/9 of a block when exposed to air.
            // Crossed kelp quads otherwise reach the block ceiling and pierce that surface.
            setup.append("if(!lumen_fluid&&lumen_originalKelp(lumen_quadState())&&lumen_originalFluidMaterial(lumen_originalCenter)>=0&&lumen_originalPackedMaterial(lumen_originalCenter+vec3(0,1,0))!=0xffffffffu&&lumen_originalFluidMaterial(lumen_originalCenter+vec3(0,1,0))<0){lumen_legacyVertex.y=min(lumen_legacyVertex.y,lumen_originalCenter.y+8.0/9.0-0.5-0.001);}\n");
        }
        if(materialLookup!=null){
            String opposite="(floor("+center+"+fract(lumenLegacyCamera.cameraPositionLow.xyz)+q.normal*0.001)+0.5-fract(lumenLegacyCamera.cameraPositionLow.xyz))";
            setup.append("if(lumen_fluid&&lumen_originalFluidMaterial(lumen_originalCenter)<0&&lumen_originalFluidMaterial(").append(opposite).append(")>=0)lumen_originalCenter=").append(opposite).append(";\n");
        }
        if(vertex.attributes().containsKey("at_tangent"))setup.append("if(lumen_fluid){lumen_legacyNormal=vec3(0,1,0);vec3 t=vec3(q.tangent.x,0,q.tangent.z);q.tangent=vec4(dot(t,t)>1e-12?normalize(t):vec3(1,0,0),q.tangent.w*(q.normal.y<0?-1:1));}\n");
        if(!vertex.attributes().containsKey("at_tangent"))setup.append("if(lumen_fluid)lumen_legacyNormal=vec3(0,1,0);\n");
        if(vertex.attributes().containsKey("at_midBlock")){
            String emission=materialLookup!=null&&materialLookup.contains("float lumen_originalEmission(")?"lumen_originalEmission(lumen_quadState())":"0";
            setup.append("at_midBlock=").append(vertex.attributes().get("at_midBlock")).append("((lumen_originalCenter-LumenTerrainPosition)*64.0").append(vertex.attributes().get("at_midBlock").equals("vec4")?","+emission:"").append(");\n");
        }
        if(vertex.attributes().containsKey("mc_midTexCoord"))setup.append("mc_midTexCoord=").append(vertex.attributes().get("mc_midTexCoord")).append("(q.midUV").append(vertex.attributes().get("mc_midTexCoord").equals("vec4")?",0,1":vertex.attributes().get("mc_midTexCoord").equals("vec3")?",0":"").append(");\n");
        if(vertex.attributes().containsKey("at_tangent"))setup.append("at_tangent=").append(vertex.attributes().get("at_tangent")).append("(q.tangent);\n");
        if(vertex.attributes().containsKey("mc_Entity")){
            // A quad centroid is not a source block position (crossed plants, inset
            // faces and random model offsets can put it in a neighbouring block).
            // Never borrow a neighbour's animation/material ID for an unstamped mesh.
            String blockMaterial="-1";
            if(materialLookup.contains("int lumen_originalStateMaterial(")){
                setup.append("uint lumen_sourceState=lumen_quadState();\n");
                blockMaterial="(lumen_sourceState!=0u?lumen_originalStateMaterial(lumen_sourceState):-1)";
            }
            setup.append("mc_Entity=").append(vertex.attributes().get("mc_Entity")).append("(vec4(float(lumen_fluid?lumen_originalFluidMaterial(lumen_originalCenter):").append(blockMaterial).append("),0,0,0));\n");
        }
        return decoded+"\n"+mesh+"\nvec4 lumen_legacyVertex,lumen_legacyColor,lumen_legacyUV,lumen_legacyLight;vec3 lumen_legacyNormal;\n"+attributes+original+"\n"+(materialLookup==null?"":materialLookup)+"\nvoid main(){"+setup+"lumen_original_main();gl_Position.z="+(shadow?"(gl_Position.w+gl_Position.z)":"(gl_Position.w-gl_Position.z)")+"*0.5;}\n";
    }
    /** Distant Horizons' Blaze3D LOD vertex; attribute names are Lumen's, so authored identifiers cannot collide. */
    public static final VertexFormat DISTANT_HORIZONS_FORMAT=VertexFormat.builder(0).addAttribute("lumen_dhPosition",com.mojang.blaze3d.GpuFormat.RGB16_UINT)
        .addAttribute("lumen_dhMeta",com.mojang.blaze3d.GpuFormat.R16_UINT).addAttribute("lumen_dhColor",com.mojang.blaze3d.GpuFormat.RGBA8_UNORM)
        .addAttribute("lumen_dhMaterial",com.mojang.blaze3d.GpuFormat.R8_UINT).addAttribute("lumen_dhNormal",com.mojang.blaze3d.GpuFormat.R8_UINT)
        .addAttribute("lumen_dhTile",com.mojang.blaze3d.GpuFormat.R16_UINT).build();
    /**
     * Iris's dh_terrain vertex ABI: camera-relative gl_Vertex, LOD color, face normal, 0..1 light coordinates
     * with identity texture matrices, and dhMaterialId. The view is the gbuffer view; the projection is dhProjection.
     */
    public static String distantVertex(LegacyShaderCompiler.Program vertex,LegacyShaderCompiler.Program fragment,LegacyExpressions expressions,Map<String,String> uniforms)throws IOException{
        var aliases=new HashMap<>(uniforms);
        String modelView="lumenLegacyCamera.viewRotation",projection="lumenLegacyExtras.dhProjection";
        aliases.put("lumen_gl_ModelViewMatrix",modelView);aliases.put("lumen_gl_ProjectionMatrix",projection);
        aliases.put("lumen_gl_ModelViewProjectionMatrix","("+projection+"*"+modelView+")");
        aliases.put("lumen_gl_NormalMatrix","transpose(inverse(mat3("+modelView+")))");
        aliases.put("modelViewMatrix",modelView);aliases.put("projectionMatrix",projection);
        String original=LegacyPostPrograms.bridge(vertex,true,expressions,aliases,false).replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");
        original=original.replaceAll("\\bin\\s+(?:vec4|vec3)\\s+lumen_legacy(?:Vertex|Color|Normal|UV|Light)\\s*;","");
        original=original.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*(?:void)?\\s*\\)","void lumen_original_main()");
        original=original.replaceAll("\\bout\\s+gl_PerVertex\\s*\\{\\s*vec4\\s+gl_Position\\s*;\\s*\\}\\s*;","");
        // Iris supplies DH light coordinates in 0..1 and replaces both texture matrices with identity.
        original=original.replace("mat4[2](mat4(1),mat4(vec4(1.0/256,0,0,0),vec4(0,1.0/256,0,0),vec4(0,0,1,0),vec4(0,0,0,1)))","mat4[2](mat4(1),mat4(1))");
        var attributes=new StringBuilder();
        for(var attribute:new TreeMap<>(vertex.attributes()).entrySet()){
            String name=attribute.getKey(),type=attribute.getValue();
            original=original.replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?\\bin\\s+"+Pattern.quote(type)+"\\s+"+Pattern.quote(name)+"\\s*;","");
            // Iris binds no other attributes for DH; OpenGL then reads its default.
            attributes.append(type).append(' ').append(name).append('=').append(type.equals("vec4")?"vec4(0,0,0,1)":type+"(0)").append(';');
        }
        return """
            #version 450
            in uvec3 lumen_dhPosition;in uint lumen_dhMeta;in vec4 lumen_dhColor;in uint lumen_dhMaterial;in uint lumen_dhNormal;in uint lumen_dhTile;
            layout(std140) uniform LumenDistantDraw {vec4 lumenDistantOrigin;};
            vec4 lumen_legacyVertex,lumen_legacyColor,lumen_legacyUV,lumen_legacyLight;vec3 lumen_legacyNormal;
            int dhMaterialId;
            const vec3 lumen_dhNormals[6]=vec3[](vec3(0,-1,0),vec3(0,1,0),vec3(0,0,-1),vec3(0,0,1),vec3(-1,0,0),vec3(1,0,0));
            """+attributes+pruneVaryings(original,fragment.source())+"""

            void main(){
                // Micro offsets close horizontal seams between LOD columns: 0b00zzyyxx, 01 positive, 11 negative.
                uint lumen_dhMicro=(lumen_dhMeta&0xFF00u)>>8u,lumen_dhLight=lumen_dhMeta&0xFFu;
                float lumen_dhX=(lumen_dhMicro&1u)!=0u?lumenDistantOrigin.w:0.0,lumen_dhZ=(lumen_dhMicro&16u)!=0u?lumenDistantOrigin.w:0.0;
                if((lumen_dhMicro&2u)!=0u)lumen_dhX=-lumen_dhX;if((lumen_dhMicro&32u)!=0u)lumen_dhZ=-lumen_dhZ;
                lumen_legacyVertex=vec4(lumenDistantOrigin.xyz+vec3(lumen_dhPosition)+vec3(lumen_dhX,0,lumen_dhZ),1);
                lumen_legacyColor=lumen_dhColor;lumen_legacyNormal=lumen_dhNormals[min(lumen_dhNormal,5u)];
                lumen_legacyUV=vec4(0,0,0,1);lumen_legacyLight=vec4((float(lumen_dhLight/16u)+0.5)/16.0,(float(lumen_dhLight%16u)+0.5)/16.0,0,1);
                dhMaterialId=int(lumen_dhMaterial);
                lumen_original_main();gl_Position.z=(gl_Position.w-gl_Position.z)*0.5;
            }
            """;
    }
    /** Native linker compacts locations, so only fragment-consumed varyings remain outputs. */
    private static String isolateNativeConstants(String original,String nativeSource){
        var declarations=Pattern.compile("\\bconst\\s+\\w+\\s+(\\w+)\\s*=").matcher(nativeSource);
        while(declarations.find()){
            String name=declarations.group(1);
            if(Pattern.compile("\\bconst\\s+\\w+\\s+"+Pattern.quote(name)+"\\s*=").matcher(original).find())original=original.replaceAll("\\b"+Pattern.quote(name)+"\\b","lumen_original_"+name);
        }return original;
    }
    private static String isolateNativeVaryings(String decoded,String nativeSource,String original){
        var declarations=Pattern.compile("\\bout\\s+\\w+\\s+([^;{}]+);").matcher(nativeSource);
        while(declarations.find())for(String declaration:declarations.group(1).split(",")){
            String name=declaration.strip();if(!name.matches("\\w+"))continue;
            if(Pattern.compile("\\b\\w+\\s+"+Pattern.quote(name)+"\\s*[;=,)]").matcher(original).find())decoded=decoded.replaceAll("\\b"+Pattern.quote(name)+"\\b","lumen_nativeVarying_"+name);
        }
        return decoded;
    }
    public static String pruneVaryings(String vertex,String fragment){
        return pruneVaryings(vertex,fragment,false);
    }
    static String pruneVaryings(String vertex,String fragment,boolean geometry){
        if(fragment.startsWith("#define LUMEN_EXTENDED_STAGES"))return vertex;
        var supplied=new HashSet<String>();
        var existing=Pattern.compile("(?m)(?:^|(?<=;))\\h*(?:layout\\s*\\([^)]*\\)\\s*)?(?:flat\\s+|smooth\\s+|noperspective\\s+)?out\\s+\\w+\\s+([^;{}]+);").matcher(vertex);
        while(existing.find())for(String variable:existing.group(1).split(","))supplied.add(variable.strip());
        var defaults=new StringBuilder();var initializers=new StringBuilder();
        var required=Pattern.compile("(?m)(?:^|(?<=;))\\h*(?:layout\\s*\\([^)]*\\)\\s*)?((?:flat\\s+|smooth\\s+|noperspective\\s+)?)in\\s+(\\w+)\\s+([^;{}]+);").matcher(fragment);
        while(required.find())for(String variable:required.group(3).split(","))if(supplied.add(variable.strip())){
            // Iris repairs active inputs omitted by a preceding stage with a
            // typed zero initializer. Preserve interpolation qualifiers too.
            String name=variable.strip();
            if(!name.matches("\\w+"))throw new IllegalArgumentException("Cannot repair missing original varying declaration: "+name);
            defaults.append(required.group(1)).append("out ").append(required.group(2)).append(' ').append(name).append(";\n");
            initializers.append(name).append('=').append(required.group(2)).append("(0);");
        }
        var consumed=new HashSet<String>();var declaration=Pattern.compile("\\b(?:flat\\s+|smooth\\s+|noperspective\\s+)?in\\s+\\w+\\s+([^;{}]+);").matcher(fragment);
        while(declaration.find())for(String variable:declaration.group(1).split(","))consumed.add(variable.strip());
        var output=Pattern.compile("\\b((?:flat\\s+|smooth\\s+|noperspective\\s+)?)out\\s+(\\w+)\\s+([^;{}]+);").matcher(vertex);var result=new StringBuffer();
        while(output.find()){
            var replacement=new StringBuilder();for(String variable:output.group(3).split(","))replacement.append(consumed.contains(variable.strip())?output.group(1)+"out ":"").append(output.group(2)).append(' ').append(variable.strip()).append(';');
            output.appendReplacement(result,java.util.regex.Matcher.quoteReplacement(replacement.toString()));
        }output.appendTail(result);
        String linked=result.toString();
        // EmitVertex makes geometry outputs undefined for the following vertex.
        // Initialize missing inputs at every emission, including helper functions.
        if(geometry)linked=linked.replaceAll("\\bEmitVertex\\s*\\(\\s*\\)\\s*;",java.util.regex.Matcher.quoteReplacement("{"+initializers+"EmitVertex();}"));
        linked=linked.replaceFirst("\\bvoid\\s+(?:lumen_original_main|main)\\s*\\(\\s*(?:void)?\\s*\\)\\s*\\{","$0"+initializers);
        if(linked.startsWith("#version")){int newline=linked.indexOf('\n');return linked.substring(0,newline+1)+defaults+linked.substring(newline+1);}
        return defaults+linked;
    }
}
