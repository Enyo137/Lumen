package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteOrder;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.enyo.lumen.client.pack.*;
import org.joml.*;

/** Reads IDs through the same GPU lookup as original geometry, using actual loaded chunk sections. */
public final class LegacyMaterialProof implements AutoCloseable {
    private final ComputeGraph graph;
    private final FrameUniforms uniforms=new FrameUniforms();
    private final TextureTarget scene=new TextureTarget("Legacy material proof",4,1,false,GpuFormat.RGBA32_FLOAT);
    private final ShaderProgram program;
    private final BlockPos origin;
    private boolean grown;
    public LegacyMaterialProof(BlockPos origin)throws Exception{
        this.origin=origin;
        var images=new LinkedHashMap<String,NativeShaderPack.StorageImage>();LegacyMaterialVolume.resources(images);
        images.put("proof_regions",new NativeShaderPack.StorageImage("R32_UINT",64,65,1,true,false,false,false));
        var properties=Map.of("legacy.block.10002","minecraft:stone minecraft:oak_button","legacy.block.10304","minecraft:short_grass","legacy.block.10003","minecraft:glowstone","legacy.block.10004","minecraft:water:level=0","legacy.block.10005","minecraft:oak_stairs:waterlogged=true",
            "legacy.entity.105","minecraft:glow_squid betternether:firefly","legacy.item.5","torch minecraft:lantern");
        var ids=new LegacyMaterialMap(properties);
        var tagged=new LegacyMaterialMap(Map.of("legacy.block.6000","%planks","legacy.block.6001","%minecraft:logs:axis=x",
            "legacy.block.6002","%wool","legacy.block.6003","minecraft:white_wool"));
        var blocks=net.minecraft.world.level.block.Blocks.OAK_LOG;
        var axis=net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS;
        if(tagged.block(net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState())!=6000||
            tagged.block(net.minecraft.world.level.block.Blocks.BIRCH_PLANKS.defaultBlockState())!=6000||
            tagged.block(blocks.defaultBlockState().setValue(axis,net.minecraft.core.Direction.Axis.X))!=6001||
            tagged.block(blocks.defaultBlockState().setValue(axis,net.minecraft.core.Direction.Axis.Y))!=-1||
            tagged.block(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse("minecraft:white_wool")).defaultBlockState())!=6003||
            tagged.block(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse("minecraft:red_wool")).defaultBlockState())!=6002)
            throw new AssertionError("Original block tags, state filters or explicit mapping priority failed");
        // Item/entity tags (IRIS_TAG_SUPPORT): exact names outrank tags, unprefixed tags are minecraft:.
        var taggedObjects=new LegacyMaterialMap(Map.of("legacy.item.7000","%minecraft:redstone_ores","legacy.item.7001","minecraft:deepslate_redstone_ore",
            "legacy.entity.7100","%skeletons"));
        if(taggedObjects.item(net.minecraft.resources.Identifier.parse("minecraft:redstone_ore"))!=7000||
            taggedObjects.item(net.minecraft.resources.Identifier.parse("minecraft:deepslate_redstone_ore"))!=7001||
            taggedObjects.item(net.minecraft.resources.Identifier.parse("minecraft:stone"))!=-1||
            taggedObjects.entity(net.minecraft.resources.Identifier.parse("minecraft:stray"))!=7100||
            taggedObjects.entity(net.minecraft.resources.Identifier.parse("minecraft:zombie"))!=-1)
            throw new AssertionError("Original item/entity tags or explicit mapping priority failed");
        if(ids.entity(net.minecraft.resources.Identifier.parse("minecraft:glow_squid"))!=105||ids.entity(net.minecraft.resources.Identifier.parse("betternether:firefly"))!=105||
            ids.item(net.minecraft.resources.Identifier.parse("minecraft:torch"))!=5||ids.item(net.minecraft.resources.Identifier.parse("minecraft:lantern"))!=5)throw new AssertionError("Original namespaced entity/item IDs failed");
        var legacy=new LegacyPack(Map.of(),properties,Map.of(),Map.of(),Map.of(),List.of());
        var pack=new NativeShaderPack("proof","proof",1,Map.of(),Map.of(),List.of(),"",Map.of(),Map.of(),Map.of(),Set.of(),false,null,null,Map.of(),null,images,null,legacy);
        graph=new ComputeGraph(pack);uniforms.configure(pack);
        var fragment=LegacyShaderCompiler.translate("materials.fsh","""
            #version 130
            uniform vec3 cameraPosition;
            void main(){gl_FragColor=vec4(0);}
            """,LegacyShaderCompiler.Stage.FRAGMENT);
        String source=LegacyPostPrograms.bridge(fragment,false,new LegacyExpressions(Map.of()),Map.of(),false);
        source=source.replaceFirst("void main\\(\\)","void lumen_unused_main()");
        source+=LegacyMaterialVolume.GLSL+"\nvoid main(){vec3 base=vec3("+origin.getX()+","+origin.getY()+","+origin.getZ()+")+0.5-lumenLegacyCamera.cameraPosition.xyz;"+
            "lumen_legacyOutput0=gl_FragCoord.x<1?vec4(float(lumen_originalMaterial(base+vec3(0,-1,3))),float(lumen_originalMaterial(base+vec3(0,0,3))),float(lumen_originalMaterial(base+vec3(48,0,0))),float(lumen_originalMaterial(base+vec3(1,0,3)))):gl_FragCoord.x<2?"+
            "vec4(float(lumen_originalFluidMaterial(base+vec3(1,0,3))),float(lumen_originalMaterial(base+vec3(2,0,3))),float(lumen_originalFluidMaterial(base+vec3(2,0,3))),float(lumen_originalFluidMaterial(base+vec3(0,-1,3)))):gl_FragCoord.x<3?vec4("+
            stateMaterial(net.minecraft.world.level.block.Blocks.SHORT_GRASS)+","+stateMaterial(net.minecraft.world.level.block.Blocks.HAY_BLOCK)+","+stateMaterial(net.minecraft.world.level.block.Blocks.OAK_BUTTON)+",float(lumen_originalKelp("+(net.minecraft.world.level.block.Block.getId(net.minecraft.world.level.block.Blocks.KELP.defaultBlockState())+1)+"u))*float(texelFetch(LumenVolume_proof_regions,ivec2(63,64),0).r)*float(texelFetch(LumenVolume_proof_regions,ivec2(63,3),0).r)*float(texelFetch(LumenVolume_proof_regions,ivec2(0,4),0).r)):vec4("+
            stateEmission(net.minecraft.world.level.block.Blocks.STONE)+","+stateEmission(net.minecraft.world.level.block.Blocks.GLOWSTONE)+","+stateEmission(net.minecraft.world.level.block.Blocks.TORCH)+",lumen_originalEmission(0u));}";
        program=new ShaderProgram("legacy_material_proof",ShaderProgram.FULLSCREEN_VERTEX,StorageShader.decorate(source,pack,null),List.of(),List.of(GpuFormat.RGBA32_FLOAT),true);
        graph.register(program.pipeline);program.compile();WorldGeometryChanges.watch();
    }
    private static String stateMaterial(net.minecraft.world.level.block.Block block){return "float(lumen_originalStateMaterial("+(net.minecraft.world.level.block.Block.getId(block.defaultBlockState())+1)+"u))";}
    private static String stateEmission(net.minecraft.world.level.block.Block block){return "lumen_originalEmission("+(net.minecraft.world.level.block.Block.getId(block.defaultBlockState())+1)+"u)";}
    public void read(boolean reset,Consumer<float[]> result,Consumer<Throwable> error){
        var client=Minecraft.getInstance();var f=FrameContext.empty();
        var context=new FrameContext(f.projection(),f.view(),new Vector3d(origin.getX()+0.75+(reset?0:17),origin.getY()+0.25,origin.getZ()-0.25),
            client.level.dimension().identifier().toString(),client.level,client.level.getGameTime(),0,0,0,0,0,0,0,0,f.fogColor(),f.fogDistances(),128,0,new Vector2f());
        uniforms.update(context,4,1,!reset);uniforms.updateLegacy(context,null);graph.beginFrame(context,reset,uniforms);graph.barrier();
        // This isolated proof preloads the scene before checking distant lookup cells.
        // Each production preparation step remains bounded by the same section budget.
        int preparations=0;while(graph.materialPreparationPending()&&preparations++<1000){graph.beginFrame(context,false,uniforms);if(graph.preparedMaterialSections()>LegacyMaterialVolume.SECTION_BUDGET)throw new AssertionError("Material streaming exceeded its preparation budget");}
        if(graph.materialPreparationPending())throw new AssertionError("Material preparation queue did not drain");
        // More copy metadata than the default LWJGL stack can hold. Verify a batch
        // boundary and the final pixel through GPU readback, not just allocation.
        var upload=java.nio.ByteBuffer.allocateDirect(64*65*4).order(ByteOrder.nativeOrder());
        var regions=new ArrayList<ComputeGraph.ImageRegion>();
        for(int i=0;i<64*65;i++){upload.putInt(1);regions.add(new ComputeGraph.ImageRegion(i%64,i/64,0,1,1,1,i*4L));}
        upload.flip();graph.uploadRegions("proof_regions",upload,regions);
        if(!reset&&!grown){graph.growImage(LegacyMaterialVolume.CELLS,graph.imageWidth(LegacyMaterialVolume.CELLS),graph.imageHeight(LegacyMaterialVolume.CELLS)*2);grown=true;}
        try(var pass=RenderSystem.getDevice().createCommandEncoder().createRenderPass(()->"Legacy classification",scene.getColorTextureView(),Optional.empty())){
            pass.setPipeline(program.pipeline);uniforms.bind(pass);pass.draw(3,1,0,0);
        }
        var buffer=RenderSystem.getDevice().createBuffer(()->"Legacy classification readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,64);
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(scene.getColorTexture(),buffer,0,()->{
            try(var read=buffer.map(true,false)){var data=read.data().order(ByteOrder.nativeOrder());var values=new float[16];for(int i=0;i<16;i++)values[i]=data.getFloat(i*4);result.accept(values);}
            catch(Throwable t){error.accept(t);}finally{buffer.close();}
        },0);
    }
    @Override public void close(){WorldGeometryChanges.unwatch();program.retire();graph.close();uniforms.close();scene.destroyBuffers();}
}
