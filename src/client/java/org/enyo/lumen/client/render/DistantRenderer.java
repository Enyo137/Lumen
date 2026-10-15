package org.enyo.lumen.client.render;

import java.util.*;
import java.nio.*;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.*;import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.blaze3d.systems.*;import com.mojang.renderpearl.api.commands.*;import com.mojang.renderpearl.api.device.*;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Bounded observed-terrain heightfield fallback, plus external provider geometry. */
final class DistantRenderer implements AutoCloseable {
    private record Chunk(long version,long generation,List<DistantGeometry.Triangle> triangles) { }
    private final LinkedHashMap<Long,Chunk> cache=new LinkedHashMap<>(64,.75f,true);
    private final ShaderProgram program;
    private final NativeShaderPack.Geometry geometry;
    private Object world;
    void releaseWorld(){world=null;cache.clear();uploaded=List.of();}
    private long tick=Long.MIN_VALUE;
    private long sampledRevision=Long.MIN_VALUE;
    private int sampledX=Integer.MIN_VALUE,sampledZ=Integer.MIN_VALUE,sampledRadius;
    private boolean pendingUpdates=true;
    private long cacheScans;
    private List<DistantGeometry.Triangle> uploaded=List.of();
    private double uploadX=Double.NaN,uploadY,uploadZ;
    private long vertexUploads;
    private GpuBuffer vertices;
    private ByteBuffer staging;
    private int capacity;
    private final NativeShaderPack pack;
    public int retainedChunks,triangleCount;
    DistantRenderer(String generation,NativeShaderPack pack){
        this.pack=pack;geometry=pack.geometry().get("distantTerrain");
        String fragment=GeometryProgram.defines(geometry.fragmentSource(),GeometryStage.DISTANT,false);
        fragment=fragment.replace("#define LumenGeometryTexture Sampler0","#define LUMEN_GEOMETRY_TEXTURED 0\n#define LUMEN_GEOMETRY_PORTAL 0");
        fragment=fragment.replaceAll("(?:(?:flat|smooth|noperspective)\\s+)?\\bin\\s+vec2\\s+LumenGeometryUV\\b","flat in vec2 LumenGeometryUV");
        fragment=StorageShader.decorate(fragment,pack,null);
        var inputs=ShaderReflection.inputs(fragment,geometry.outputs().size()+1,GeometryProgram.INPUTS);
        if(!fragment.contains("gl_FragDepth")){
            fragment=fragment.replaceFirst("\\bvoid\\s+main\\s*\\(\\s*\\)","void lumen_distant_fragment()");
            fragment+="\nnoperspective in float LumenDistantRawDepth;\nvoid main(){lumen_distant_fragment();gl_FragDepth=LumenDistantRawDepth>=1e-7?LumenDistantRawDepth:1e-7/(1+max(-LumenDistantRawDepth,0)*65536);}\n";
        }
        String declarations="";
        for(String value:List.of("vec3 LumenGeometryPosition","vec3 LumenGeometryViewPosition","vec3 LumenGeometryNormal","vec2 LumenGeometryUV","vec4 LumenGeometryColor","vec2 LumenGeometryLight","vec4 LumenGeometryOverlay"))declarations+=(inputs.contains(value.substring(value.indexOf(' ')+1))?(value.endsWith("LumenGeometryUV")?"flat out ":"out "):"")+value+";\n";
        String hook=geometry.vertexSource()==null?"vec3 LumenGeometryVertex(vec3 p){return p;}":geometry.vertexSource().replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");
        String vertex="""
            #version 450
            in vec3 Position; in vec2 UV0; in vec4 Color;
            noperspective out float LumenDistantRawDepth;
            layout(std140) uniform LumenCamera {mat4 projection;mat4 inverseProjection;mat4 viewRotation;mat4 inverseViewRotation;mat4 previousProjection;mat4 previousViewRotation;vec4 cameraPosition;vec4 previousCameraPosition;vec4 cameraOrigin;vec4 cameraLocal;vec4 cameraDelta;vec4 temporalJitter;};
            """+declarations+hook+"""
            void main(){LumenGeometryPosition=LumenGeometryVertex(Position-cameraLocal.xyz);LumenGeometryViewPosition=(viewRotation*vec4(LumenGeometryPosition,1)).xyz;
            LumenGeometryNormal=vec3(0,1,0);LumenGeometryUV=UV0;LumenGeometryColor=Color;LumenGeometryLight=vec2(1);LumenGeometryOverlay=vec4(0,0,0,1);
            gl_Position=projection*vec4(LumenGeometryViewPosition,1);
            LumenDistantRawDepth=gl_Position.z/gl_Position.w;
            if(gl_Position.z<=0)gl_Position.z=gl_Position.w*1e-7/(1+length(LumenGeometryViewPosition)/4096);}
            """;
        var formats=new ArrayList<GpuFormat>();formats.add(GpuFormat.RGBA8_UNORM);geometry.outputs().forEach(name->formats.add(GpuFormat.valueOf(pack.targets().get(name).format())));
        program=new ShaderProgram(generation+"/distant",StorageShader.decorate(vertex,pack,null),fragment,List.of(),formats,true,new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,true),true,DefaultVertexFormat.POSITION_TEX_COLOR);
    }
    void draw(RenderTarget scene,FrameContext context,FrameUniforms uniforms,Map<String,NamedTarget> targets){
        var level=Minecraft.getInstance().level;if(level==null)return;
        if(world!=level){cache.clear();uploaded=List.of();uploadX=Double.NaN;world=level;tick=Long.MIN_VALUE;sampledRevision=Long.MIN_VALUE;pendingUpdates=true;}
        var changes=WorldGeometryChanges.get(level);int cx=(int)Math.floor(context.camera().x)>>4,cz=(int)Math.floor(context.camera().z)>>4;
        int radius=Math.min(128,Minecraft.getInstance().options.getEffectiveRenderDistance());
        if(tick!=context.gameTicks()&&(pendingUpdates||changes.revision!=sampledRevision||cx!=sampledX||cz!=sampledZ||radius!=sampledRadius)){
            tick=context.gameTicks();sampledRevision=changes.revision;sampledX=cx;sampledZ=cz;sampledRadius=radius;pendingUpdates=false;cacheScans++;int updates=0;
            for(int z=cz-radius;z<=cz+radius;z++)for(int x=cx-radius;x<=cx+radius;x++){
                if((x-cx)*(x-cx)+(z-cz)*(z-cz)>radius*radius)continue;
                var chunk=level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false);if(chunk==null)continue;
                long key=ChunkPos.pack(x,z),version=changes.generation;
                for(int y=level.getMinY()>>4;y<=level.getMaxY()>>4;y++)version=Math.max(version,changes.version(net.minecraft.core.SectionPos.asLong(x,y,z)));
                var old=cache.get(key);if(old!=null&&old.version==version&&old.generation==changes.generation)continue;if(updates++>=8){pendingUpdates=true;continue;}
                var triangles=new ArrayList<DistantGeometry.Triangle>();
                for(int dz=0;dz<16;dz+=4)for(int dx=0;dx<16;dx+=4){
                    int px=x*16+dx,pz=z*16+dz;var sample=DistantSurface.sample(level,chunk,px,pz);if(sample==null)continue;
                    double py=sample.height();var pos=sample.position();var state=sample.state();
                    int color=0xff000000|state.getMapColor(level,pos).col,stateId=Block.getId(state);
                    int material=material(state);
                    var a=new DistantGeometry.Vertex(px,py,pz,color,material,stateId);var b=new DistantGeometry.Vertex(px+4,height(level,px+4,pz,py),pz,color,material,stateId);
                    var c=new DistantGeometry.Vertex(px+4,height(level,px+4,pz+4,py),pz+4,color,material,stateId);var d=new DistantGeometry.Vertex(px,height(level,px,pz+4,py),pz+4,color,material,stateId);
                    triangles.add(new DistantGeometry.Triangle(a,b,c));triangles.add(new DistantGeometry.Triangle(a,c,d));
                }cache.put(key,new Chunk(version,changes.generation,List.copyOf(triangles)));
            }
            while(cache.size()>65536){var iterator=cache.keySet().iterator();iterator.next();iterator.remove();}
        }
        var triangles=DistantGeometry.collect(level,new net.minecraft.world.phys.Vec3(context.camera().x,context.camera().y,context.camera().z));retainedChunks=0;
        for(var entry:cache.entrySet()){
            int x=ChunkPos.getX(entry.getKey()),z=ChunkPos.getZ(entry.getKey());
            if(Math.abs(x-cx)>128||Math.abs(z-cz)>128||level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false)!=null)continue;
            retainedChunks++;triangles.addAll(entry.getValue().triangles);
        }
        triangleCount=triangles.size();if(triangles.isEmpty())return;
        int required=triangles.size()*3*24;
        if(required>capacity){capacity=Integer.highestOneBit(required-1)<<1;if(vertices!=null)vertices.close();vertices=RenderSystem.getDevice().createBuffer(()->"Lumen distant vertices",GpuBuffer.USAGE_VERTEX|GpuBuffer.USAGE_COPY_DST,capacity);staging=ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder());}
        double ox=Math.floor(context.camera().x/4096)*4096,oy=Math.floor(context.camera().y/4096)*4096,oz=Math.floor(context.camera().z/4096)*4096;
        if(ox!=uploadX||oy!=uploadY||oz!=uploadZ||!uploaded.equals(triangles)){
            var data=staging.clear();data.limit(required);
            for(var triangle:triangles){vertex(data,triangle.a(),ox,oy,oz);vertex(data,triangle.b(),ox,oy,oz);vertex(data,triangle.c(),ox,oy,oz);}
            data.flip();RenderSystem.getDevice().createCommandEncoder().writeToBuffer(vertices.slice(0,required),data);
            uploaded=List.copyOf(triangles);uploadX=ox;uploadY=oy;uploadZ=oz;vertexUploads++;
        }
        program.compile();var descriptor=RenderPassDescriptor.builder(()->"Lumen distant terrain").withColorAttachment(scene.getColorTextureView(),Optional.empty()).withDepthAttachment(scene.getDepthTextureView(),OptionalDouble.empty()).withRenderArea(new RenderPass.RenderArea(0,0,scene.width,scene.height));
        for(String output:geometry.outputs())descriptor.withColorAttachment(targets.get(output).current().mips.getFirst());
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(descriptor.build())){pass.setPipeline(org.enyo.lumen.client.render.NativePipelines.resolve(program.pipeline));uniforms.bind(pass);pass.setVertexBuffer(0,vertices.slice());pass.draw(triangles.size()*3,1,0,0);}
    }
    void register(ComputeGraph graph){graph.register(program.pipeline);}
    private static double height(net.minecraft.client.multiplayer.ClientLevel level,int x,int z,double fallback){var chunk=level.getChunkSource().getChunk(x>>4,z>>4,ChunkStatus.FULL,false);if(chunk==null)return fallback;var sample=DistantSurface.sample(level,chunk,x,z);return sample==null?fallback:sample.height();}
    long cacheScans(){return cacheScans;}
    long vertexUploads(){return vertexUploads;}
    private static void vertex(ByteBuffer data,DistantGeometry.Vertex v,double x,double y,double z){
        data.putFloat((float)(v.x()-x)).putFloat((float)(v.y()-y)).putFloat((float)(v.z()-z));data.putFloat(v.material()).putFloat(v.blockState());
        int color=v.argb();data.put((byte)(color>>16)).put((byte)(color>>8)).put((byte)color).put((byte)(color>>24));
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    private int material(net.minecraft.world.level.block.state.BlockState state){
        if(pack.materials()==null)return 0;String block=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();int result=0,specificity=-1;
        for(var entry:pack.materials().blocks().entrySet()){
            String selector=entry.getKey();int bracket=selector.indexOf('[');if(!(bracket<0?selector:selector.substring(0,bracket)).equals(block))continue;
            int count=0;boolean matches=true;
            if(bracket>=0)for(String pair:selector.substring(bracket+1,selector.length()-1).split(",")){
                String[] value=pair.split("=",2);var property=state.getBlock().getStateDefinition().getProperty(value[0]);
                if(property==null||!((net.minecraft.world.level.block.state.properties.Property)property).getName(state.getValue(property)).equals(value[1])){matches=false;break;}count++;
            }
            if(matches&&count>specificity){result=entry.getValue();specificity=count;}
        }return result;
    }
    @Override public void close(){if(vertices!=null)vertices.close();program.retire();cache.clear();}
}
