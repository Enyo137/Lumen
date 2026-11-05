package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Quad attributes derived from the exact mesh submitted to the native renderer. */
public final class LegacyMeshAttributes {
    private static final Set<RenderPipeline> PIPELINES=Collections.newSetFromMap(new WeakHashMap<>());
    private LegacyMeshAttributes(){}
    public static void register(RenderPipeline pipeline){PIPELINES.add(pipeline);}
    public static boolean needed(RenderPipeline pipeline){return PIPELINES.contains(pipeline);}
    public static boolean sodium(RenderPipeline pipeline){return pipeline.getLocation().getNamespace().equals("sodium");}
    public static String source(VertexFormat format,boolean sodium){return source(format,sodium,true);}
    public static String source(VertexFormat format,boolean sodium,boolean tangent){return source(format,sodium,tangent,true,true);}
    public static String source(VertexFormat format,boolean sodium,boolean tangent,boolean midUV,boolean center){
        if(format.getVertexSize()%4!=0)throw new IllegalArgumentException("Legacy vertex pulling requires word-aligned vertices");
        String positions,uvs,stamp;
        if(sodium){
            if(format.getVertexSize()!=20)throw new IllegalArgumentException("Unknown Sodium compressed vertex layout");
            positions="uvec2 p=uvec2(lumenMesh.words[b],lumenMesh.words[b+1]);uvec3 hi=(uvec3(p.x)>>uvec3(0,10,20))&1023u,lo=(uvec3(p.y)>>uvec3(0,10,20))&1023u;return vec3((hi<<10)|lo)*(32.0/1048576.0)-8.0;";
            uvs="uint p=lumenMesh.words[b+3];uvec2 uv=uvec2(p&65535u,p>>16);vec2 bias=vec2((uv>>15)*2u)-1.0;return vec2(uv&32767u)/32768.0+bias*u_TexCoordShrink;";
            stamp="uint nibble=(lumenMesh.words[b]>>30)|((lumenMesh.words[b+1]>>30)<<2);result|=nibble<<(i*4u);";
        }else{
            var position=format.getElements().stream().filter(e->e.name().equals("Position")).findFirst().orElseThrow();
            var uv=format.getElements().stream().filter(e->e.name().equals("UV0")).findFirst().orElse(null);
            if(position.format()!=GpuFormat.RGB32_FLOAT||position.offset()%4!=0||uv!=null&&(uv.format()!=GpuFormat.RG32_FLOAT||uv.offset()%4!=0))throw new IllegalArgumentException("Unsupported legacy mesh position/UV layout");
            positions="b+="+(position.offset()/4)+"u;return uintBitsToFloat(uvec3(lumenMesh.words[b],lumenMesh.words[b+1],lumenMesh.words[b+2]));";
            uvs=uv==null?"return vec2(0);":"b+="+(uv.offset()/4)+"u;return uintBitsToFloat(uvec2(lumenMesh.words[b],lumenMesh.words[b+1]));";
            var light=format.getElements().stream().filter(e->e.name().equals("UV2")).findFirst().orElse(null);
            stamp=light!=null&&format.getVertexSize()==28&&light.offset()==24?
                "uint light=lumenMesh.words[b+6u];uint state=((light>>8)&255u)|((light>>16)&65280u);if(i==0u)result=state;else if(result!=state)return 0u;":"return 0u;";
        }
        String source= """
            layout(std430,set=2,binding=0) readonly buffer LumenNativeMesh {uint words[];} lumenMesh;
            """+(sodium?"":"layout(push_constant) uniform LumenVertexSlice {layout(offset=64) uint lumenVertexBase;layout(offset=68) uint lumenQuadOrigin;};\n")+
            // Sodium's shared arenas allocate from their end, which need not be
            // divisible by four vertices. Each command in a batch has its own
            // base vertex; a single push constant cannot describe all of them.
            "uint lumen_quadFirst(){uint vertex=uint(gl_VertexIndex);return vertex-((vertex-"+(sodium?"uint(gl_BaseVertexARB)":"lumenQuadOrigin")+")&3u);}\n"+
            "vec3 lumen_quadPosition(uint vertex){uint b=lumenVertexBase+vertex*"+(format.getVertexSize()/4)+"u;"+positions+"}\n"+
            "vec2 lumen_quadUV(uint vertex){uint b=lumenVertexBase+vertex*"+(format.getVertexSize()/4)+"u;"+uvs+"}\n"+
            "uint lumen_quadState(){uint first=lumen_quadFirst();uint result=0u;for(uint i=0u;i<4u;i++){uint b=lumenVertexBase+(first+i)*"+(format.getVertexSize()/4)+"u;"+stamp+"}return result;}\n"+"""
            struct LumenQuadAttributes {vec3 normal;vec4 tangent;vec2 midUV;vec3 center;};
            LumenQuadAttributes lumen_quadAttributes(){
                uint first=lumen_quadFirst();
                vec3 p0=lumen_quadPosition(first),p1=lumen_quadPosition(first+1u),p2=lumen_quadPosition(first+2u),p3=lumen_quadPosition(first+3u);
                vec2 t0=lumen_quadUV(first),t1=lumen_quadUV(first+1u),t2=lumen_quadUV(first+2u),t3=lumen_quadUV(first+3u);
                vec3 e1=p1-p0,e2=p2-p0,n=cross(e1,e2);float area=dot(n,n);
                n=area>1e-16?n*inversesqrt(area):vec3(0,1,0);
                vec2 d1=t1-t0,d2=t2-t0;float determinant=d1.x*d2.y-d1.y*d2.x;
                vec3 t,b;
                if(abs(determinant)>1e-12){t=(e1*d2.y-e2*d1.y)/determinant;b=(e2*d1.x-e1*d2.x)/determinant;}
                else{t=cross(abs(n.y)<0.9?vec3(0,1,0):vec3(1,0,0),n);b=cross(n,t);}
                t-=n*dot(t,n);float lengthSquared=dot(t,t);
                if(lengthSquared<1e-16)t=cross(abs(n.y)<0.9?vec3(0,1,0):vec3(1,0,0),n);
                t=normalize(t);
                return LumenQuadAttributes(n,vec4(t,dot(cross(n,t),b)<0?-1:1),(t0+t1+t2+t3)*0.25,(p0+p1+p2+p3)*0.25);
            }
            """;
        if(!tangent){
            int start=source.indexOf("vec2 d1=t1-t0"),end=source.indexOf("return LumenQuadAttributes(n,vec4(t,");
            source=source.substring(0,start)+source.substring(end).replace("vec4(t,dot(cross(n,t),b)<0?-1:1)","vec4(0)");
        }
        if(!center)source=source.replace(",p3=lumen_quadPosition(first+3u)","").replace("(p0+p1+p2+p3)*0.25","vec3(0)");
        if(!midUV){
            source=source.replace("(t0+t1+t2+t3)*0.25","vec2(0)");
            source=source.replace(",t3=lumen_quadUV(first+3u)","");
            if(!tangent)source=source.replace("vec2 t0=lumen_quadUV(first),t1=lumen_quadUV(first+1u),t2=lumen_quadUV(first+2u);","");
        }
        return source;
    }
    public static String drawParameters(String source){
        int end=source.indexOf('\n');
        return source.substring(0,end+1)+"#extension GL_ARB_shader_draw_parameters : require\n"+source.substring(end+1);
    }
    public static String sodiumPushConstant(String source){
        var block=java.util.regex.Pattern.compile("(layout\\s*\\(push_constant\\)\\s*uniform\\s+\\w+\\s*\\{)([^}]*)(})").matcher(source);
        if(!block.find())throw new IllegalArgumentException("Sodium push-constant block is missing");
        return block.replaceFirst(java.util.regex.Matcher.quoteReplacement(block.group(1)+block.group(2)+"layout(offset=64) uint lumenVertexBase;layout(offset=68) uint lumenQuadOrigin;"+block.group(3)));
    }
}
