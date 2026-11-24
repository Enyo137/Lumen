package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.systems.RenderPass;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Iterator;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.SodiumTerrainLists;
import org.enyo.lumen.client.render.ShadowRenderer;
import org.enyo.lumen.client.render.SodiumTerrainBounds;
import org.enyo.lumen.client.render.TerrainOcclusion;
import org.enyo.lumen.client.render.TerrainOcclusionRegion;
import org.enyo.lumen.client.render.TerrainOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sodium 0.9.2 for Minecraft 26.2 walks the region lists twice per terrain pass inside render():
 * once filling each region's cached batch, then again to draw. The regions whose batch came out
 * nonempty are captured in the first walk, in its order (reversed for translucency), so the draw
 * walk skips empty regions before binding their buffers.
 */
@Mixin(value=DefaultChunkRenderer.class,remap=false)
public abstract class SodiumTerrainListsMixin {
    @Unique private final SodiumTerrainLists lumen$passLists=new SodiumTerrainLists();
    @Inject(method="render",at=@At("HEAD"))
    private void lumen$begin(ChunkRenderMatrices matrices,ChunkRenderListIterable lists,TerrainRenderPass pass,CameraTransform camera,
            FogParameters fog,boolean cull,com.mojang.blaze3d.textures.GpuSampler sampler,com.mojang.blaze3d.buffers.GpuBufferSlice uniform,
            com.mojang.blaze3d.buffers.GpuBuffer offsets,CallbackInfo ci){
        var manager=LumenShaderManager.INSTANCE;
        lumen$passLists.begin(lists,TerrainOptions.DRAW_LISTS&&ShadowRenderer.drawing==null&&(manager==null||manager.activeRenderer()==null));
        if (pass == DefaultTerrainRenderPasses.SOLID && TerrainOptions.OCCLUSION && ShadowRenderer.drawing == null) {
            TerrainOcclusion.beginSolid(pass.getTarget(), matrices.projection(), matrices.modelView(), camera.x, camera.y, camera.z);
        }
    }
    @ModifyExpressionValue(method="render",at=@At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;isEmpty()Z",ordinal=0))
    private boolean lumen$nonempty(boolean empty,@Local ChunkRenderList list,@Local(argsOnly=true) TerrainRenderPass pass,
            @Local(argsOnly=true) CameraTransform camera){
        if (!empty) {
            lumen$passLists.add(list, pass);
            if (pass == DefaultTerrainRenderPasses.SOLID && TerrainOcclusion.collecting()) {
                var region = list.getRegion();
                TerrainOcclusion.consider((TerrainOcclusionRegion) region,
                        (region.getOriginX() - camera.intX) - camera.fracX,
                        (region.getOriginY() - camera.intY) - camera.fracY,
                        (region.getOriginZ() - camera.intZ) - camera.fracZ,
                        SodiumTerrainBounds.WIDTH_BLOCKS, SodiumTerrainBounds.HEIGHT_BLOCKS, SodiumTerrainBounds.LENGTH_BLOCKS);
            }
        }
        return empty;
    }
    @ModifyExpressionValue(method="render",at=@At(value="INVOKE",
            target="Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;isEmpty()Z",ordinal=1))
    private boolean lumen$skipHidden(boolean empty,@Local ChunkRenderList list,@Local MultiDrawBatch batch,
            @Local(argsOnly=true) TerrainRenderPass pass) {
        return empty || (pass == DefaultTerrainRenderPasses.SOLID && TerrainOcclusion.currentSolid()
                && TerrainOcclusion.skip((TerrainOcclusionRegion) list.getRegion(), batch.size));
    }
    @Inject(method="render",at=@At(value="INVOKE",target="Lcom/mojang/blaze3d/systems/RenderPass;close()V",ordinal=0))
    private void lumen$queryBeforeClose(CallbackInfo ci,@Local RenderPass renderPass,
            @Local(argsOnly=true) TerrainRenderPass pass) {
        if (pass == DefaultTerrainRenderPasses.SOLID) TerrainOcclusion.drawQueries(renderPass);
    }
    @ModifyExpressionValue(method="render",at=@At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/render/chunk/lists/ChunkRenderListIterable;iterator(Z)Ljava/util/Iterator;",ordinal=1))
    private Iterator<ChunkRenderList> lumen$drawLists(Iterator<ChunkRenderList> original,@Local(argsOnly=true) ChunkRenderListIterable lists,@Local(argsOnly=true) TerrainRenderPass pass){
        lumen$passLists.finish();
        var captured=lumen$passLists.forPass(lists,pass);
        return captured==lists?original:captured.iterator(false);
    }
}
