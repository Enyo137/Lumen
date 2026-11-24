package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Developer GPU proof: checks raw quad reads with a deliberately unaligned descriptor slice. */
public final class LegacyMeshProof {
    private LegacyMeshProof(){}
    /** Exercise the injected encoder, not just the bit packing helper. */
    public static void verifySourceEncoder(){
        if(!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium"))return;
        var encoder=new net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex().getEncoder();
        var vertices=new net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder.Vertex[4];
        for(int i=0;i<4;i++){
            vertices[i]=new net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder.Vertex();
            vertices[i].x=i&1;vertices[i].y=i>>1;vertices[i].z=0;vertices[i].u=(i&1)*0.125f;vertices[i].v=(i>>1)*0.125f;
            vertices[i].color=-1;vertices[i].light=0x00f000f0;
        }
        var half=net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;
        var upper=net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER;
        var lower=net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER;
        var states=List.of(net.minecraft.world.level.block.Blocks.ROSE_BUSH.defaultBlockState().setValue(half,lower),
            net.minecraft.world.level.block.Blocks.ROSE_BUSH.defaultBlockState().setValue(half,upper),
            net.minecraft.world.level.block.Blocks.LILAC.defaultBlockState().setValue(half,lower),
            net.minecraft.world.level.block.Blocks.LILAC.defaultBlockState().setValue(half,upper),
            net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState(),net.minecraft.world.level.block.Blocks.COBBLESTONE_WALL.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SNOWY,true));
        var memory=org.lwjgl.system.MemoryUtil.memAlloc(states.size()*80);
        try{
            long pointer=org.lwjgl.system.MemoryUtil.memAddress(memory);
            for(var state:states){
                var previous=LegacyTerrainStamp.enter(state);
                long start=pointer;
                try{pointer=encoder.write(pointer,0,vertices,0);}finally{LegacyTerrainStamp.restore(previous);}
                if(pointer!=start+80)throw new AssertionError("Unexpected Sodium quad stride");
                int actual=0;
                for(int i=0;i<4;i++)actual|=((org.lwjgl.system.MemoryUtil.memGetInt(start+i*20L)>>>30)|((org.lwjgl.system.MemoryUtil.memGetInt(start+i*20L+4)>>>30)<<2))<<(i*4);
                int expected=net.minecraft.world.level.block.Block.getId(state)+1;
                if(actual!=expected)throw new AssertionError("Sodium source-state encoder: "+state+" expected "+expected+" got "+actual);
            }
            if(LegacyTerrainStamp.state()!=0)throw new AssertionError("Source state leaked out of the model scope");
        }finally{org.lwjgl.system.MemoryUtil.memFree(memory);}
    }
    /** Run the authored wind function on Vulkan: roots fixed, shared seams equal, solids fixed. */
    public static AutoCloseable drawSolasWind(TextureTarget scene)throws java.io.IOException{
        var root=java.nio.file.Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b");
        var pack=new org.enyo.lumen.client.pack.ShaderPackRepository(root.getParent()).load(root.getFileName().toString());
        var ids=new LegacyMaterialMap(pack.legacy().properties());
        var half=net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;
        var plants=List.of(net.minecraft.world.level.block.Blocks.LILAC,net.minecraft.world.level.block.Blocks.SUNFLOWER,
            net.minecraft.world.level.block.Blocks.ROSE_BUSH,net.minecraft.world.level.block.Blocks.PEONY,
            net.minecraft.world.level.block.Blocks.TALL_GRASS,net.minecraft.world.level.block.Blocks.LARGE_FERN);
        var solidIds=new java.util.ArrayList<Integer>();
        for(var block:List.of(net.minecraft.world.level.block.Blocks.OAK_LOG,net.minecraft.world.level.block.Blocks.COBBLESTONE_WALL,
            net.minecraft.world.level.block.Blocks.HAY_BLOCK,net.minecraft.world.level.block.Blocks.OAK_BUTTON,net.minecraft.world.level.block.Blocks.GRASS_BLOCK))
            for(var state:block.getStateDefinition().getPossibleStates())solidIds.add(ids.block(state));
        var assertions=new StringBuilder();
        for(var plant:plants){
            int lower=ids.block(plant.defaultBlockState().setValue(half,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER));
            int upper=ids.block(plant.defaultBlockState().setValue(half,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
            assertions.append("mc_Entity.x=").append(lower).append(";a=getWavingBlocks(seam,1,1);ok=ok&&length(getWavingBlocks(root,0,1)-root)<1e-6;")
                .append("mc_Entity.x=").append(upper).append(";ok=ok&&length(a-getWavingBlocks(seam,0,1))<1e-6;moved=moved||length(a-seam)>1e-5;");
        }
        for(int id:new java.util.TreeSet<>(solidIds))assertions.append("mc_Entity.x=").append(id).append(";ok=ok&&length(getWavingBlocks(seam,1,1)-seam)<1e-6;");
        // The original file is read unchanged; no shaderpack source is modified.
        String wave=java.nio.file.Files.readString(root.resolve("shaders/lib/pbr/waving.glsl"));
        String fragment="#version 450\n#define WAVING_PLANTS\n#define WAVING_LEAVES\nfloat frameTimeCounter=0;vec3 cameraPosition=vec3(0);vec4 mc_Entity=vec4(0);\n"+wave+
            "\nlayout(location=0) out vec4 color;void main(){frameTimeCounter=gl_FragCoord.x*0.317;vec3 root=vec3(7,0,5),seam=vec3(7,1,5),a;bool ok=true,moved=false;"+
            assertions+"color=ok&&moved?vec4(0,1,0,1):vec4(1,0,0,1);}";
        var program=new ShaderProgram("solas_wind_proof","#version 450\nin vec3 Position;void main(){gl_Position=vec4(Position,1);}",fragment,List.of(),List.of(GpuFormat.RGBA8_UNORM),false,null,true,DefaultVertexFormat.POSITION);
        program.compile();
        var data=ByteBuffer.allocateDirect(36).order(ByteOrder.nativeOrder());
        for(float value:new float[]{-1,-1,0,3,-1,0,-1,3,0})data.putFloat(value);data.flip();
        var vertices=RenderSystem.getDevice().createBuffer(()->"Solas wind proof",GpuBuffer.USAGE_VERTEX,data);
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Solas wind continuity",scene.getColorTextureView(),java.util.Optional.of(new org.joml.Vector4f()))){
            pass.setPipeline(program.pipeline);pass.setVertexBuffer(0,vertices.slice());pass.draw(3,1,0,0);
        }
        return ()->{program.retire();vertices.close();};
    }
    public static AutoCloseable draw(NativeShaderPack pack,TextureTarget scene){
        return draw(pack,scene,0);
    }
    public static AutoCloseable drawStamp(NativeShaderPack pack,TextureTarget scene,boolean sodium){return draw(pack,scene,sodium?2:1);}
    public static AutoCloseable drawEntity(NativeShaderPack pack,TextureTarget scene){return draw(pack,scene,3);}
    public static AutoCloseable drawEntityOldOrigin(NativeShaderPack pack,TextureTarget scene){return draw(pack,scene,3,true);}
    public static AutoCloseable drawSodiumBatch(NativeShaderPack pack,TextureTarget scene,boolean oldOrigin,boolean indirect){return draw(pack,scene,2,oldOrigin,indirect?2:1);}
    private static AutoCloseable draw(NativeShaderPack pack,TextureTarget scene,int mode){
        return draw(pack,scene,mode,false);
    }
    private static AutoCloseable draw(NativeShaderPack pack,TextureTarget scene,int mode,boolean oldOrigin){
        return draw(pack,scene,mode,oldOrigin,0);
    }
    private static AutoCloseable draw(NativeShaderPack pack,TextureTarget scene,int mode,boolean oldOrigin,int batch){
        boolean sodium=mode==2;
        var format=sodium?com.mojang.blaze3d.vertex.VertexFormat.builder(0)
            .addAttribute("a_Position",GpuFormat.RG32_UINT).addAttribute("a_Color",GpuFormat.RGBA8_UNORM)
            .addAttribute("a_TexCoord",GpuFormat.RG16_UINT).addAttribute("a_LightAndData",GpuFormat.RGBA8_UINT).build():mode==3?DefaultVertexFormat.ENTITY:DefaultVertexFormat.BLOCK;
        var graph=new ComputeGraph(new NativeShaderPack("mesh","mesh",1,java.util.Map.of(),java.util.Map.of(),List.of(),"",java.util.Map.of(),java.util.Map.of(),java.util.Map.of(),java.util.Set.of(),false,null,null,java.util.Map.of(),null,java.util.Map.of(),null,pack.legacy(),pack.buffers()));
        String mesh=LegacyMeshAttributes.source(format,sodium);
        if(oldOrigin)mesh=mesh.replace("uint first=lumen_quadFirst();","uint first=uint(gl_VertexIndex)&~3u;");
        String vertex="#version 450\n"+(sodium?"layout(push_constant) uniform StampSlice {layout(offset=64) uint lumenVertexBase;layout(offset=68) uint lumenQuadOrigin;};const float u_TexCoordShrink=0;\n":mode==3?"in vec3 Position;in vec4 Color;in vec2 UV0;in ivec2 UV1;in ivec2 UV2;in vec3 Normal;\n"
            // Every attribute of the format, in order: Minecraft 26.2's Vulkan rebind counts declared inputs (see LumenVertexInputs).
            :"in vec3 Position;in vec4 Color;in vec2 UV0;in ivec2 UV2;\n")+mesh+"\nflat out vec4 proof;void main(){LumenQuadAttributes q=lumen_quadAttributes();"+
            (mode==0||mode==3?"proof=vec4(q.normal.z,q.tangent.x,q.midUV.x,q.center.x);":mode==1?"uint state=lumen_quadState();proof=vec4(float(state&255u)/255.0,float(state>>8)/255.0,vec2(UV2)/255.0);":"uint state=lumen_quadState();proof=vec4(float(state&255u)/255.0,float(state>>8)/255.0,q.normal.z,q.midUV.x);")+
            "gl_Position=vec4("+(sodium?"lumen_quadPosition(uint(gl_VertexIndex))":"Position")+".xy,0,1);}";
        if(sodium)vertex=LegacyMeshAttributes.drawParameters(vertex);
        var program=new ShaderProgram("legacy_mesh_proof_"+mode+(oldOrigin?"_old_origin":""),vertex,"#version 450\nflat in vec4 proof;layout(location=0) out vec4 color;void main(){color=proof;}",List.of(),List.of(GpuFormat.RGBA8_UNORM),false,null,true,format);
        graph.register(program.pipeline);LegacyMeshAttributes.register(program.pipeline);program.compile();
        int stride=format.getVertexSize(),prefix=mode%3+1,first=prefix+4;
        var data=ByteBuffer.allocateDirect(4+(prefix+8)*stride).order(ByteOrder.nativeOrder()).putInt(0xdeadbeef);
        float[][] points={{-1,-1,0,0},{3,-1,1,0},{-1,3,0,1},{3,3,1,1}};
        if(batch!=0)points=new float[][]{{-1,-1,0,0},{1,-1,1,0},{1,1,1,1},{-1,1,0,1}};
        for(int i=0;i<prefix+8;i++){
            int corner=(i-prefix)&3;var p=i<first?new float[4]:points[corner];int stamp=i<first?0:0xa35d;
            if(sodium){
                int x=(int)((p[0]+8)*32768),y=(int)((p[1]+8)*32768),z=8*32768;
                int hi=(x>>>10)|((y>>>10)<<10)|((z>>>10)<<20),lo=(x&1023)|((y&1023)<<10)|((z&1023)<<20);
                data.putInt(LegacyTerrainStamp.positionHi(hi,stamp,corner)).putInt(LegacyTerrainStamp.positionLo(lo,stamp,corner)).putInt(-1)
                    .putInt((int)(p[2]*32767)|((int)(p[3]*32767)<<16)).putInt(0);
            }else{
                int start=data.position();
                for(var element:format.getElements()){
                    int offset=start+element.offset();
                    switch(element.name()){
                        case "Position"->{data.putFloat(offset,p[0]);data.putFloat(offset+4,p[1]);data.putFloat(offset+8,0);}
                        case "Color"->data.putInt(offset,-1);
                        case "UV0"->{data.putFloat(offset,p[2]);data.putFloat(offset+4,p[3]);}
                        case "UV2"->data.putInt(offset,mode==1?LegacyTerrainStamp.lightWord(0x00ec002c,stamp):0x00ec002c);
                        case "Normal"->{data.put(offset,(byte)0);data.put(offset+1,(byte)0);data.put(offset+2,(byte)127);}
                    }
                }
                data.position(start+stride);
            }
        }
        data.flip();var vertices=RenderSystem.getDevice().createBuffer(()->"Lumen legacy quad proof",GpuBuffer.USAGE_VERTEX,data);
        var indexData=ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).putInt(0).putInt(1).putInt(2);
        if(batch!=0)indexData.putInt(2).putInt(3).putInt(0);
        indexData.flip();
        var indices=RenderSystem.getDevice().createBuffer(()->"Lumen quad offset indices",GpuBuffer.USAGE_INDEX,indexData);
        GpuBuffer commands=null;
        if(batch==2){var commandData=ByteBuffer.allocateDirect(20).order(ByteOrder.nativeOrder()).putInt(6).putInt(1).putInt(0).putInt(first).putInt(0);commandData.flip();commands=RenderSystem.getDevice().createBuffer(()->"Misaligned Sodium indirect command",GpuBuffer.USAGE_INDIRECT_PARAMETERS,commandData);}
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Lumen legacy quad read",scene.getColorTextureView(),java.util.Optional.of(new org.joml.Vector4f()))){
            pass.setPipeline(program.pipeline);pass.setVertexBuffer(0,vertices.slice(4,(prefix+8)*stride));
            if(mode==0)pass.draw(3,1,first,0);
            else{
                pass.setIndexBuffer(indices,com.mojang.blaze3d.IndexType.INT);
                if(batch==2)pass.drawIndexedIndirect(commands.slice(),1);
                else if(batch==1){var commandData=ByteBuffer.allocateDirect(12).order(ByteOrder.nativeOrder()).asIntBuffer();commandData.put(0).put(6).put(first).flip();pass.multiDrawIndexed(commandData,1,0,1);}
                else pass.drawIndexed(3,1,0,first,0);
            }
        }
        if(graph.meshDescriptorCount()!=1)throw new AssertionError("Native vertex slices allocated duplicate descriptors for one backing buffer");
        var indirectCommands=commands;
        return ()->{program.retire();vertices.close();indices.close();if(indirectCommands!=null)indirectCommands.close();graph.close();};
    }
}
