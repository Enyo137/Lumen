package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.vulkan.*;
import org.enyo.lumen.client.render.ComputeGraph;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VulkanRenderPass.class)
public abstract class VulkanStoragePassMixin {
    @Shadow @Final private VkCommandBuffer commandBuffer;
    @Shadow protected VulkanRenderPipeline pipeline;
    @Unique private com.mojang.blaze3d.buffers.GpuBufferSlice lumen$mesh;
    @Unique private int lumen$quadOrigin;
    @Unique private com.mojang.blaze3d.pipeline.RenderPipeline lumen$logical;
    @Inject(method="setPipeline",at=@At("HEAD"))
    private void lumen$logicalPipeline(com.mojang.blaze3d.pipeline.RenderPipeline logical,CallbackInfo ci){lumen$logical=logical;}
    @Inject(method="drawIndexed",at=@At("HEAD"))
    private void lumen$indexedOrigin(int count,int instances,int firstIndex,int vertexOffset,int firstInstance,CallbackInfo ci){lumen$quadOrigin=vertexOffset;}
    @Inject(method="draw",at=@At("HEAD"))
    private void lumen$drawOrigin(int count,int instances,int firstVertex,int firstInstance,CallbackInfo ci){lumen$quadOrigin=firstVertex;}
    @Inject(method={"multiDrawIndexed","drawIndexedIndirect","multiDraw","drawIndirect"},at=@At("HEAD"))
    private void lumen$multiOrigin(CallbackInfo ci){lumen$quadOrigin=0;}
    @Inject(method="setVertexBuffer",at=@At("HEAD"))
    private void lumen$vertexSlice(int slot,com.mojang.blaze3d.buffers.GpuBufferSlice slice,CallbackInfo ci){if(slot==0)lumen$mesh=slice;}
    @Inject(method="pushDescriptors",at=@At("RETURN"))
    private void lumen$images(CallbackInfo ci) {
        if(pipeline!=null) {
            var graph=ComputeGraph.graphics(lumen$logical);
            if(graph!=null){
                graph.bindGraphics(commandBuffer,pipeline.pipelineLayout());
                if(org.enyo.lumen.client.render.LegacyMeshAttributes.needed(lumen$logical))graph.bindMesh(commandBuffer,pipeline,lumen$mesh,lumen$quadOrigin,lumen$logical);
            }
        }
    }
}
