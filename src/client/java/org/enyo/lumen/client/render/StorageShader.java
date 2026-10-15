package org.enyo.lumen.client.render;

import java.util.*;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Separate descriptor set leaves Minecraft/Sodium's native bindings and push constants intact. */
public final class StorageShader {
    private StorageShader() { }
    public static List<String> names(NativeShaderPack pack) { return pack.images().keySet().stream().sorted().toList(); }
    private static final java.util.regex.Pattern IMAGE_LAYOUT=java.util.regex.Pattern.compile("layout\\s*\\(([^)]*)\\)\\s*(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s+)*uniform\\s+(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s+)*[iu]?image\\w*\\s+(\\w+)\\s*;");
    private static Map<String,String> authoredImageFormats(String source){
        var result=new TreeMap<String,String>();var matcher=IMAGE_LAYOUT.matcher(source);
        while(matcher.find())for(String qualifier:matcher.group(1).split(",")){
            String value=qualifier.strip();if(value.matches("(?:r|rg|rgba)(?:8|16|32)(?:f|i|ui|_snorm)?|rgb10_a2(?:ui)?|r11f_g11f_b10f"))result.put(matcher.group(2),value);
        }return result;
    }
    /** Extra descriptors preserve bitwise aliases used by OpenGL image load/store. */
    // Source audits also decorate packs without constructing a ComputeGraph.
    // Weak keys keep those packs collectible after their repository cache expires.
    private static final java.lang.ref.ReferenceQueue<NativeShaderPack> IMAGE_VIEW_QUEUE=new java.lang.ref.ReferenceQueue<>();
    private static final Map<PackKey,Map<String,String>> IMAGE_VIEWS=new HashMap<>();
    private static final class PackKey extends java.lang.ref.WeakReference<NativeShaderPack>{
        private final int hash;
        PackKey(NativeShaderPack pack,java.lang.ref.ReferenceQueue<NativeShaderPack> queue){super(pack,queue);hash=System.identityHashCode(pack);}
        @Override public int hashCode(){return hash;}
        @Override public boolean equals(Object other){return this==other||other instanceof PackKey key&&get()!=null&&get()==key.get();}
    }
    public static synchronized Map<String,String> imageViews(NativeShaderPack pack){
        java.lang.ref.Reference<? extends NativeShaderPack> expired;while((expired=IMAGE_VIEW_QUEUE.poll())!=null)IMAGE_VIEWS.remove(expired);
        // NativeShaderPack is a record: its structural hash traverses every shader
        // and uniform map. Each draw source only needs the same live pack's cache.
        var views=IMAGE_VIEWS.get(new PackKey(pack,null));
        if(views==null){views=findImageViews(pack);IMAGE_VIEWS.put(new PackKey(pack,IMAGE_VIEW_QUEUE),views);}
        return views;
    }
    static synchronized void releaseImageViews(NativeShaderPack pack){IMAGE_VIEWS.remove(new PackKey(pack,null));}
    private static Map<String,String> findImageViews(NativeShaderPack pack){
        var result=new TreeMap<String,String>();
        if(pack.legacy()!=null)for(var program:pack.legacy().programs().values())authoredImageFormats(program.source()).forEach((name,format)->{
            var image=pack.images().get(name);if(image!=null&&!storageFormat(image.format()).equals(format))result.put(name+"@"+format,format);
        });return result;
    }
    public static List<String> computeSamplers(NativeShaderPack pack){return pack.passes().stream().filter(pass->pass.compute()!=null).flatMap(pass->pass.inputs().keySet().stream()).distinct().sorted().toList();}
    public static Set<String> computeImages(NativeShaderPack pack){
        var names=new HashSet<String>();
        for(var pass:pack.passes())if(pass.compute()!=null){var matcher=java.util.regex.Pattern.compile("uniform\\s+(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s+)*[iu]?image\\w*\\s+(\\w+)\\s*;").matcher(pass.compute().source());while(matcher.find())if(pass.inputs().containsKey(matcher.group(1)))names.add(matcher.group(1));}
        return names;
    }
    public static String decorate(String source, NativeShaderPack pack, NativeShaderPack.Compute compute) {
        var authoredFormats=authoredImageFormats(source);var variants=new ArrayList<>(imageViews(pack).keySet());
        if(pack.legacy()!=null)try{source=org.enyo.lumen.client.pack.LegacyResources.decorate(source,pack);}catch(java.io.IOException e){throw new IllegalArgumentException(e);}
        if(compute!=null){
            var samplers=computeSamplers(pack);for(int i=0;i<samplers.size();i++)source=source.replaceAll("(?:layout\\s*\\([^)]*\\)\\s*)?uniform\\s+([iu]?sampler\\w*)\\s+"+java.util.regex.Pattern.quote(samplers.get(i))+"\\s*;","layout(set=2,binding="+i+") uniform $1 "+samplers.get(i)+";");
            var images=computeImages(pack);for(int i=0;i<samplers.size();i++)if(images.contains(samplers.get(i))){
                var matcher=java.util.regex.Pattern.compile("(?:layout\\s*\\(([^)]*)\\)\\s*)?((?:(?:readonly|writeonly|coherent|volatile|restrict)\\s+)*uniform\\s+(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s+)*[iu]?image\\w*\\s+"+java.util.regex.Pattern.quote(samplers.get(i))+"\\s*;)").matcher(source);
                var result=new StringBuffer();while(matcher.find()){String qualifiers=matcher.group(1)==null?"":matcher.group(1).replaceAll("(?:set|binding)\\s*=\\s*\\d+\\s*,?","").strip().replaceAll("^,|,$","");matcher.appendReplacement(result,java.util.regex.Matcher.quoteReplacement("layout(set=2,binding="+i+(qualifiers.isEmpty()?"":","+qualifiers)+") "+matcher.group(2)));}matcher.appendTail(result);source=result.toString();
            }
        }
        if (pack.images().isEmpty() && org.enyo.lumen.client.pack.LegacyResources.buffers(pack).isEmpty()) return source;
        var version = java.util.regex.Pattern.compile("(?m)^\\h*#version\\h+\\d+[^\\r\\n]*").matcher(source);
        if (!version.find()) throw new IllegalArgumentException("Storage shaders need a version line.");
        var declarations = new StringBuilder("\n#define LUMEN_STORAGE 1\n");
        var names = names(pack);
        for (int i=0;i<names.size();i++) {
            String name=names.get(i); var image=pack.images().get(name);
            boolean read=compute==null || compute.reads().contains(name) || name.startsWith("lumen_");
            boolean write=compute==null ? image.geometryWrites() : compute.writes().contains(name);
            if (!read && !write) continue;
            String type=image.dimensions()+"D", prefix=image.format().endsWith("UINT") ? "u" : image.format().endsWith("SINT") ? "i" : "";
            String samplerPrefix=prefix;
            String format=switch(image.format()) {
                case "R8_UINT" -> "r8ui"; case "R32_UINT" -> "r32ui";
                case "R16_UINT" -> "r16ui";case "RG32_UINT" -> "rg32ui";
                case "R32_FLOAT" -> "r32f"; case "RGBA8_UNORM" -> "rgba8";
                case "RGBA16_FLOAT" -> "rgba16f"; case "RGBA32_FLOAT" -> "rgba32f";
                default -> storageFormat(image.format());
            };
            int binding=i;String authored=authoredFormats.get(name);
            if(authored!=null&&variants.contains(name+"@"+authored)){
                binding=names.size()*2+1+org.enyo.lumen.client.pack.LegacyResources.buffers(pack).size()+variants.indexOf(name+"@"+authored);
                format=authored;prefix=format.endsWith("ui")?"u":format.endsWith("i")?"i":"";
            }
            declarations.append("layout(set=1,binding=").append(binding).append(',').append(format).append(") uniform ")
                    .append(write ? read ? "coherent " : "writeonly " : "readonly ")
                    .append(prefix).append("image").append(type).append(" LumenImage_").append(name).append(";\n");
            if (read) declarations.append("layout(set=1,binding=").append(names.size()+i).append(") uniform ")
                    .append(samplerPrefix).append("sampler").append(type).append(" LumenVolume_").append(name).append(";\n");
        }
        declarations.append("layout(set=1,binding=").append(names.size()*2).append(") uniform LumenVoxel { vec4 cameraFraction; vec4 originDelta; uvec4 frameInfo; };\n")
                .append("ivec3 LumenVoxelCoord(vec3 cameraRelative, ivec3 size) { return ivec3(floor(cameraRelative + cameraFraction.xyz)) + size/2; }\n")
                .append("bool LumenVoxelInside(ivec3 p, ivec3 size) { return all(greaterThanEqual(p,ivec3(0))) && all(lessThan(p,size)); }\n");
        if(pack.materials()!=null&&pack.materials().worldData()!=null)declarations.append(WORLD_DATA);
        if(pack.materials()!=null&&pack.materials().worldData()!=null&&pack.materials().worldData().bakedModels())declarations.append(BAKED_DATA);
        if(compute!=null)declarations.append("layout(push_constant) uniform LumenCompute { uvec4 dispatchInfo; };\n");
        if (compute!=null&&!source.contains("lumenLegacyCamera")) declarations.append("""
                layout(std140,set=0,binding=0) uniform LumenFrame { vec2 resolution; float elapsedSeconds; float reserved; };
                layout(std140,set=0,binding=1) uniform LumenPass { vec4 outputInfo; vec4 passInfo; };
                layout(std140,set=0,binding=2) uniform LumenCamera {
                    mat4 projection; mat4 inverseProjection; mat4 viewRotation; mat4 inverseViewRotation;
                    mat4 previousProjection; mat4 previousViewRotation;
                    vec4 cameraPosition; vec4 previousCameraPosition; vec4 cameraPositionHigh; vec4 cameraPositionLow;
                    vec4 cameraDeltaAndHistory; vec4 jitterAndPrevious;
                };
                layout(std140,set=0,binding=3) uniform LumenWorld {
                    vec4 clocks; vec4 atmosphere; vec4 skyAngles; vec4 skyColor;
                    vec4 fogColor; vec4 fogDistances; vec4 sunDirection; vec4 environment;
                };
                layout(std140,set=0,binding=4) uniform LumenShadow {
                    mat4 shadowViewProjection; mat4 inverseShadowViewProjection;
                    vec4 shadowMapInfo; vec4 shadowLight; vec4 shadowBias;
                };
                """);
        if(compute!=null&&!source.contains("lumenLegacyCamera"))declarations.append(EnvironmentInputs.GLSL.replace("layout(std140)","layout(std140,set=0,binding=5)"));
        return source.substring(0,version.start())+"#version 450"+declarations+source.substring(version.end());
    }
    private static String storageFormat(String nativeFormat){
        var match=java.util.regex.Pattern.compile("(R|RG|RGBA)(8|16|32)_(UNORM|SNORM|FLOAT|UINT|SINT)").matcher(nativeFormat);
        if(match.matches())return match.group(1).toLowerCase(java.util.Locale.ROOT)+match.group(2)+switch(match.group(3)){case "UNORM"->"";case "SNORM"->"_snorm";case "FLOAT"->"f";case "UINT"->"ui";default->"i";};
        return switch(nativeFormat){case "RGB10A2_UNORM"->"rgb10_a2";case "RGB10A2_UINT"->"rgb10_a2ui";case "RG11B10_FLOAT"->"r11f_g11f_b10f";default->throw new IllegalArgumentException("Unknown storage format: "+nativeFormat);};
    }
    public static final String WORLD_DATA="""
        uint LumenBlockState(ivec3 p){return LumenVoxelInside(p,textureSize(LumenVolume_lumen_blocks,0))?texelFetch(LumenVolume_lumen_blocks,p,0).r:0u;}
        uint LumenBlockMaterial(ivec3 p){return LumenVoxelInside(p,textureSize(LumenVolume_lumen_materials,0))?texelFetch(LumenVolume_lumen_materials,p,0).r:0u;}
        uint LumenBlockAttributes(ivec3 p){return LumenVoxelInside(p,textureSize(LumenVolume_lumen_attributes,0))?texelFetch(LumenVolume_lumen_attributes,p,0).r:0u;}
        bool LumenBlockKnown(ivec3 p){return (LumenBlockAttributes(p)&33u)!=0u;}
        bool LumenBlockResident(ivec3 p){return (LumenBlockAttributes(p)&1u)!=0u;}
        bool LumenBlockRetained(ivec3 p){return (LumenBlockAttributes(p)&32u)!=0u;}
        vec3 LumenBlockCenter(ivec3 p){return vec3(p-textureSize(LumenVolume_lumen_blocks,0)/2)+vec3(0.5)-cameraFraction.xyz;}
        ivec3 LumenBlockCoord(vec3 position,vec3 normal){return LumenVoxelCoord(position-normal*0.001,textureSize(LumenVolume_lumen_blocks,0));}
        """;
    public static final String BAKED_DATA="""
        vec4 lumen_quad_texel(uint i){return texelFetch(LumenVolume_lumen_quad_data,ivec2(int(i%1024u),int(i/1024u)),0);}
        bool lumen_triangle_uv(vec3 p,vec3 a,vec3 b,vec3 c,vec2 ua,vec2 ub,vec2 uc,vec2 uv){
            vec3 e=b-a,f=c-a,v=p-a;
            float ee=dot(e,e),ef=dot(e,f),ff=dot(f,f),den=ee*ff-ef*ef;
            if(abs(den)<1e-12)return false;
            float y=(ff*dot(v,e)-ef*dot(v,f))/den,z=(ee*dot(v,f)-ef*dot(v,e))/den;
            if(y< -0.004||z< -0.004||y+z>1.004)return false;
            return all(lessThanEqual(abs(ua+(ub-ua)*y+(uc-ua)*z-uv),vec2(0.0001)));
        }
        bool LumenBakedTangent(ivec3 block,vec3 position,vec2 uv,out vec4 tangent,out vec3 normal) {
            tangent=vec4(1,0,0,1);normal=vec3(0,1,0);
            if(!LumenVoxelInside(block,textureSize(LumenVolume_lumen_quads,0)))return false;
            uint range=texelFetch(LumenVolume_lumen_quads,block,0).r,first=range&0xffffffu,count=range>>24u;
            vec3 p=position-(LumenBlockCenter(block)-vec3(0.5));
            for(uint q=0u;q<count;q++) {
                uint index=(first+q)*7u;vec4 a=lumen_quad_texel(index),b=lumen_quad_texel(index+1u),c=lumen_quad_texel(index+2u),d=lumen_quad_texel(index+3u);
                vec4 vs=lumen_quad_texel(index+4u);vec3 n=lumen_quad_texel(index+6u).xyz;
                if(abs(dot(p-a.xyz,n))>0.004)continue;
                vec3 lo=min(min(a.xyz,b.xyz),min(c.xyz,d.xyz))-vec3(0.004),hi=max(max(a.xyz,b.xyz),max(c.xyz,d.xyz))+vec3(0.004);
                if(any(lessThan(p,lo))||any(greaterThan(p,hi)))continue;
                if(!lumen_triangle_uv(p,a.xyz,b.xyz,c.xyz,vec2(a.w,vs.x),vec2(b.w,vs.y),vec2(c.w,vs.z),uv)
                   &&!lumen_triangle_uv(p,a.xyz,c.xyz,d.xyz,vec2(a.w,vs.x),vec2(c.w,vs.z),vec2(d.w,vs.w),uv))continue;
                tangent=lumen_quad_texel(index+5u);normal=n;return true;
            }return false;
        }
        bool LumenResolveBlock(vec3 position,vec3 surfaceNormal,vec2 uv,out ivec3 block,out vec4 tangent,out vec3 normal){
            block=LumenBlockCoord(position,surfaceNormal);
            if(LumenBakedTangent(block,position,uv,tangent,normal))return true;
            ivec3 center=block;
            // Offset and overhanging baked models can cross their owning cell.
            for(int z=-1;z<=1;z++)for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++){
                if(x==0&&y==0&&z==0)continue;
                ivec3 candidate=center+ivec3(x,y,z);
                if(LumenBakedTangent(candidate,position,uv,tangent,normal)){block=candidate;return true;}
            }
            return false;
        }
        """;
}
