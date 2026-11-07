package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.mixin.client.TerrainQueryPassAccessor;
import org.enyo.lumen.mixin.client.TerrainQueryCommandsAccessor;
import org.enyo.lumen.mixin.client.VulkanCommandsAccessor;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;
import static org.lwjgl.vulkan.VK12.*;

/**
 * Bounded asynchronous Vulkan region queries. Only stable, identical views reuse a result.
 * Tests run against opaque terrain depth before entities/cutouts; boxes write neither depth nor
 * color. A fence polled with zero timeout prevents reading old results before a reset executes.
 * No query waits, command-buffer reuse, full-screen depth copies, or per-region GPU allocations.
 */
public final class TerrainOcclusion {
    private static final int LIMIT=16;
    private static final boolean SODIUM=net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium");
    private static final TerrainVisibility VISIBILITY=new TerrainVisibility();
    private static final Matrix4f MATRIX=new Matrix4f();
    private static final Matrix4f PROJECTION=new Matrix4f(),MODEL_VIEW=new Matrix4f();
    private static double viewX,viewY,viewZ;
    private static VulkanDevice device;
    private static Slot[] slots;
    private static Slot recording;
    private static RenderPipeline pipeline;
    private static boolean active,failed,viewSet;
    private static long sceneRevision;
    private static long scannedEpoch;
    public static long queries, rejected, results;
    private static final class Slot {
        long pool,epoch;
        int count;
        GpuFence fence;
        final TerrainOcclusionRegion[] regions=new TerrainOcclusionRegion[LIMIT];
        final ByteBuffer data=MemoryUtil.memAlloc(LIMIT*8);
    }
    private TerrainOcclusion() {}
    public static boolean enabled() {
        var manager=LumenShaderManager.INSTANCE;
        return SODIUM&&TerrainOptions.OCCLUSION&&!failed&&ShadowRenderer.drawing==null
                &&(manager==null||manager.activeRenderer()==null)&&VulkanPackRenderer.isVulkan();
    }
    /** Called outside a render pass, before world drawing. */
    public static void beginFrame() {
        active=false;recording=null;viewSet=false;
        var client=Minecraft.getInstance();
        if(!enabled()||client.level==null){VISIBILITY.invalidate();return;}
        var target=client.gameRenderer.mainRenderTarget();
        if(target.getColorTexture()==null||target.getDepthTexture()==null
                ||target.getColorTexture().getFormat()!=com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM
                ||target.getDepthTexture().getFormat()!=com.mojang.renderpearl.api.GpuFormat.D32_FLOAT){VISIBILITY.invalidate();return;}
        try {
            if(slots==null)initialize();
            for(var slot:slots){
                if(slot.fence!=null&&slot.fence.awaitCompletion(0)){
                    slot.data.clear().limit(slot.count*8);
                    int status=vkGetQueryPoolResults(device.vkDevice(),slot.pool,0,slot.count,slot.data,8,VK_QUERY_RESULT_64_BIT);
                    if(status==VK_SUCCESS)for(int i=0;i<slot.count;i++){
                        if(slot.regions[i]!=null)slot.regions[i].lumen$visibility(slot.epoch,slot.data.getLong(i*8)==0);results++;
                    }
                    java.util.Arrays.fill(slot.regions,null);
                    slot.fence.close();slot.fence=null;slot.count=0;
                }
                if(recording==null&&slot.fence==null&&VISIBILITY.stable()&&scannedEpoch!=VISIBILITY.epoch())recording=slot;
            }
            if(recording!=null){
                var commands=((VulkanCommandsAccessor)device.createCommandEncoder()).lumen$commands();
                vkCmdResetQueryPool(commands,recording.pool,0,LIMIT);
            }
            active=true;
        } catch(RuntimeException failure){
            failed=true;VISIBILITY.invalidate();
            org.enyo.lumen.client.LumenClient.LOGGER.warn("Lumen terrain occlusion disabled after initialization/query failure",failure);
        }
    }
    private static void initialize() {
        device=LumenPipelineBuilder.vulkan();
        slots=new Slot[3];
        try(var stack=MemoryStack.stackPush()){
            var info=VkQueryPoolCreateInfo.calloc(stack).sType$Default().queryType(VK_QUERY_TYPE_OCCLUSION).queryCount(LIMIT);
            var handle=stack.mallocLong(1);
            for(int i=0;i<slots.length;i++){
                var slot=slots[i]=new Slot();
                int status=vkCreateQueryPool(device.vkDevice(),info,null,handle);
                if(status!=VK_SUCCESS)throw new IllegalStateException("Terrain query pool: "+status);
                slot.pool=handle.get(0);
            }
        }
        var id=net.minecraft.resources.Identifier.fromNamespaceAndPath("lumen","terrain_occlusion");
        pipeline=RenderPipeline.builder().withLocation(id)
                .withVertexShader(id).withFragmentShader(id)
                .withCull(false).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withPushConstantSize(96)
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL,false))
                .withColorTargetState(new ColorTargetState(Optional.empty(),ColorTargetState.DEFAULT.format(),ColorTargetState.WRITE_NONE)).build();
        NativePipelines.compile(pipeline,()->new LumenPipelineBuilder.Sources(VERTEX,FRAGMENT,List.of()));
    }
    /** Exactly once per frame, before Sodium's first scene terrain draw. */
    public static void view(Matrix4fc projection,Matrix4fc modelView,double x,double y,double z) {
        if(!active)return;
        if(viewSet){
            // Alternate views in the same frame must not inherit the first view's decisions.
            if(!PROJECTION.equals(projection)||!MODEL_VIEW.equals(modelView)||viewX!=x||viewY!=y||viewZ!=z){active=false;VISIBILITY.invalidate();}
            return;
        }
        viewSet=true;PROJECTION.set(projection);MODEL_VIEW.set(modelView);viewX=x;viewY=y;viewZ=z;
        MATRIX.set(projection).mul(modelView);
        var client=Minecraft.getInstance();var target=client.gameRenderer.mainRenderTarget();
        sceneRevision=ShadowBatchEpoch.revision();
        VISIBILITY.update(client.level,MATRIX,x,y,z,sceneRevision,target.width,target.height);
    }
    public static boolean hidden(TerrainOcclusionRegion region) {
        if(!active||!viewSet||ShadowRenderer.drawing!=null||sceneRevision!=ShadowBatchEpoch.revision())return false;
        boolean hidden=TerrainVisibility.hidden(region.lumen$testedEpoch(),VISIBILITY.epoch(),region.lumen$hidden());
        if(hidden&&org.enyo.lumen.client.dev.RenderPerformanceProbe.ENABLED)rejected++;
        return hidden;
    }
    public static boolean canQuery(){return active&&viewSet&&scannedEpoch!=VISIBILITY.epoch()&&recording!=null&&recording.count<LIMIT&&VISIBILITY.stable()&&sceneRevision==ShadowBatchEpoch.revision();}
    public static void finishScan(){if(recording!=null&&recording.count<LIMIT)scannedEpoch=VISIBILITY.epoch();}
    public static void query(RenderPass pass,TerrainOcclusionRegion region,float x,float y,float z,float sx,float sy,float sz) {
        if(!canQuery()||region.lumen$testedEpoch()==VISIBILITY.epoch())return;
        // Include a safety margin around section geometry; never test a near-plane crossing box.
        x-=1;y-=1;z-=1;sx+=2;sy+=2;sz+=2;
        if(!TerrainVisibility.beyondNearPlane(MATRIX,x,y,z,sx,sy,sz))return;
        if(!(pass instanceof TerrainQueryPassAccessor access)||!(access.lumen$queryBackend() instanceof TerrainQueryCommandsAccessor commands))return;
        try(var stack=MemoryStack.stackPush()){
            var constants=stack.malloc(96);MATRIX.get(0,constants);
            constants.putFloat(64,x).putFloat(68,y).putFloat(72,z).putFloat(76,0);
            constants.putFloat(80,sx).putFloat(84,sy).putFloat(88,sz).putFloat(92,0);
            pass.setPipeline(NativePipelines.require(pipeline));pass.pushConstants(constants);
            int index=recording.count;
            vkCmdBeginQuery(commands.lumen$queryCommands(),recording.pool,index,0);
            try {pass.draw(36,1,0,0);} finally {vkCmdEndQuery(commands.lumen$queryCommands(),recording.pool,index);}
            recording.regions[index]=region;recording.count++;recording.epoch=VISIBILITY.epoch();queries++;
            // Pending queries count as tested, but never hidden. Avoid resubmission while in flight.
            region.lumen$visibility(VISIBILITY.epoch(),false);
        }
    }
    /** After the world pass closes: fence covers query reset and draws without forcing a submit. */
    public static void endFrame() {
        if(recording!=null&&recording.count>0)recording.fence=RenderSystem.getDevice().createCommandEncoder().createFence();
        recording=null;active=false;
    }
    /** Device teardown has drained submitted work before this hook. */
    public static void retirePipeline(){if(pipeline!=null){NativePipelines.retire(pipeline);pipeline=null;}}
    public static void unload(){
        active=false;viewSet=false;VISIBILITY.clear();
        if(slots!=null)for(var slot:slots)if(slot!=null)java.util.Arrays.fill(slot.regions,null);
    }
    public static void close() {
        if(slots!=null)for(var slot:slots)if(slot!=null){
            if(slot.fence!=null)slot.fence.close();
            if(slot.pool!=0)vkDestroyQueryPool(device.vkDevice(),slot.pool,null);
            MemoryUtil.memFree(slot.data);
        }
        slots=null;recording=null;device=null;active=false;VISIBILITY.clear();
    }
    /** Synthetic GPU proof uses the production query path and asynchronous fence handling. */
    static void proofBegin(Object world,Matrix4fc matrix,int width,int height) {
        beginFrame();
        MATRIX.set(matrix);sceneRevision=ShadowBatchEpoch.revision();
        for(int i=0;i<4;i++)VISIBILITY.update(world,MATRIX,0,0,0,sceneRevision,width,height);
        // A synthetic fixture has no game camera; acquire/reset after making its view stable.
        beginFrame();viewSet=true;
    }
    private static final String VERTEX="""
            #version 450
            layout(push_constant) uniform Bounds { mat4 transform; vec4 origin; vec4 size; } box;
            const int corners[36]=int[36](0,2,1,1,2,3,4,5,6,5,7,6,0,1,4,1,5,4,2,6,3,3,6,7,0,4,2,2,4,6,1,3,5,3,7,5);
            void main(){
                int c=corners[gl_VertexIndex];
                vec3 p=vec3(c&1,(c>>1)&1,(c>>2)&1);
                gl_Position=box.transform*vec4(box.origin.xyz+p*box.size.xyz,1.0);
            }
            """;
    private static final String FRAGMENT="#version 450\nvoid main(){}\n";
}
