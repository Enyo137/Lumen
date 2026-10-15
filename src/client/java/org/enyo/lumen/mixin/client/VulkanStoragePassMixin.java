package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import org.enyo.lumen.client.render.ComputeGraph;
import org.enyo.lumen.client.render.LegacyMeshAttributes;
import org.enyo.lumen.client.render.LogicalPipelineAccess;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Binds Lumen's storage (set 1) and native-mesh (set 2) descriptors after Minecraft pushes set 0. */
@Mixin(VulkanRenderPass.class)
public abstract class VulkanStoragePassMixin implements LogicalPipelineAccess {
    @Shadow @Final private VkCommandBuffer commandBuffer;
    @Shadow protected VulkanRenderPipeline pipeline;
    @Unique private GpuBufferSlice lumen$mesh;
    @Unique private int lumen$quadOrigin;
    @Unique private RenderPipeline lumen$logical;
    @Override public void lumen$logical(RenderPipeline logical){lumen$logical=logical;}
    @Inject(method="drawIndexed",at=@At("HEAD"))
    private void lumen$indexedOrigin(int count,int instances,int firstIndex,int vertexOffset,int firstInstance,CallbackInfo ci){lumen$quadOrigin=vertexOffset;}
    @Inject(method="draw",at=@At("HEAD"))
    private void lumen$drawOrigin(int count,int instances,int firstVertex,int firstInstance,CallbackInfo ci){lumen$quadOrigin=firstVertex;}
    @Inject(method={"multiDrawIndexed","drawIndexedIndirect","multiDraw","drawIndirect"},at=@At("HEAD"))
    private void lumen$multiOrigin(CallbackInfo ci){lumen$quadOrigin=0;}
    @Inject(method="setVertexBuffer",at=@At("HEAD"))
    private void lumen$vertexSlice(int slot,GpuBufferSlice slice,CallbackInfo ci){if(slot==0)lumen$mesh=slice;}
    @Inject(method="pushDescriptors",at=@At("RETURN"))
    private void lumen$images(CallbackInfo ci){
        if(pipeline==null||lumen$logical==null)return;
        var graph=ComputeGraph.graphics(lumen$logical);
        if(graph==null)return;
        graph.bindGraphics(commandBuffer,pipeline.pipelineLayout());
        if(LegacyMeshAttributes.needed(lumen$logical))graph.bindMesh(commandBuffer,pipeline,lumen$mesh,lumen$quadOrigin,lumen$logical);
    }
}
