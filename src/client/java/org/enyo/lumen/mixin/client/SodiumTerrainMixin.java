package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import org.enyo.lumen.client.LumenShaderManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Optional Sodium 0.9.2 (26.3) adapter; no Sodium classes are required to load Lumen. Sodium now draws
 * into the pass it is given: Lumen's world-pass proxy and shadow pass substitute the programs, so this
 * only prepares those programs, keeps translucency replay and disables face culling for shadow casters.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public abstract class SodiumTerrainMixin {
    @WrapMethod(method="render")
    private void lumen$translucent(net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices matrices,
            net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable lists,
            net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass terrain,
            net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform camera,
            net.caffeinemc.mods.sodium.client.util.FogParameters fog,boolean indexed,
            com.mojang.renderpearl.api.commands.RenderPass pass,
            com.mojang.renderpearl.api.textures.GpuSampler sampler,com.mojang.renderpearl.api.buffers.GpuBufferSlice uniform,
            com.mojang.renderpearl.api.buffers.GpuBuffer offsets,net.minecraft.client.renderer.oit.OitStage stage,Operation<Void> original) {
        var manager=LumenShaderManager.INSTANCE;
        if((manager==null||manager.activeRenderer()==null)&&org.enyo.lumen.client.render.ShadowRenderer.drawing==null){
            if(org.enyo.lumen.client.render.TerrainOptions.OCCLUSION)
                org.enyo.lumen.client.render.TerrainOcclusion.view(matrices.projection(),matrices.modelView(),camera.x,camera.y,camera.z);
            original.call(matrices,lists,terrain,camera,fog,indexed,pass,sampler,uniform,offsets,stage);
            if(org.enyo.lumen.client.render.TerrainOptions.OCCLUSION&&terrain==net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses.SOLID&&org.enyo.lumen.client.render.TerrainOcclusion.canQuery()){
                var iterator=lists.iterator(false);
                while(iterator.hasNext()&&org.enyo.lumen.client.render.TerrainOcclusion.canQuery()){
                    var region=iterator.next().getRegion();
                    org.enyo.lumen.client.render.TerrainOcclusion.query(pass,(org.enyo.lumen.client.render.TerrainOcclusionRegion)region,
                        (float)(region.getOriginX()-camera.x),(float)(region.getOriginY()-camera.y),(float)(region.getOriginZ()-camera.z),
                        org.enyo.lumen.client.render.SodiumTerrainBounds.WIDTH_BLOCKS,
                        org.enyo.lumen.client.render.SodiumTerrainBounds.HEIGHT_BLOCKS,
                        org.enyo.lumen.client.render.SodiumTerrainBounds.LENGTH_BLOCKS);
                }
                org.enyo.lumen.client.render.TerrainOcclusion.finishScan();
            }
            return;
        }
        org.enyo.lumen.client.render.TranslucentHooks.draw(()->original.call(matrices,lists,terrain,camera,fog,indexed,pass,sampler,uniform,offsets,stage),terrain.isTranslucent());
    }
    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;getStorage(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)Lnet/caffeinemc/mods/sodium/client/render/chunk/data/SectionRenderDataStorage;"))
    private net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage lumen$visibleRegion(
            net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion region,
            net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass pass,
            Operation<net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage> original){
        if(org.enyo.lumen.client.render.TerrainOptions.OCCLUSION&&org.enyo.lumen.client.render.TerrainOcclusion.hidden((org.enyo.lumen.client.render.TerrainOcclusionRegion)region))return null;
        return original.call(region,pass);
    }
    @WrapOperation(method="render",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/systems/RenderSystem;getCompiledPipeline(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)Lcom/mojang/renderpearl/api/pipeline/CompiledRenderPipeline;"))
    private CompiledRenderPipeline lumen$prepare(RenderPipeline pipeline,Operation<CompiledRenderPipeline> original){
        var shadow=org.enyo.lumen.client.render.ShadowRenderer.drawing;
        if(shadow!=null)shadow.pipeline(pipeline);
        else{var manager=LumenShaderManager.INSTANCE;if(manager!=null&&manager.activeRenderer()!=null)manager.prepareTerrainPipelines(java.util.List.of(pipeline));}
        return original.call(pipeline);
    }
    @ModifyExpressionValue(method = "prepare", at = @At(value = "FIELD", target = "Lnet/caffeinemc/mods/sodium/client/gui/SodiumOptions$PerformanceSettings;useBlockFaceCulling:Z"))
    private boolean lumen$shadowFaces(boolean original) {
        return org.enyo.lumen.client.render.ShadowRenderer.drawing == null && original;
    }
}
