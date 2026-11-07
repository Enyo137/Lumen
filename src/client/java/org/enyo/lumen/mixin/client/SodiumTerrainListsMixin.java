package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.SodiumTerrainLists;
import org.enyo.lumen.client.render.ShadowRenderer;
import org.enyo.lumen.client.render.TerrainOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=DefaultChunkRenderer.class,remap=false)
public abstract class SodiumTerrainListsMixin {
    @Unique private final SodiumTerrainLists lumen$passLists=new SodiumTerrainLists();
    @Inject(method="prepare",at=@At("HEAD"))
    private void lumen$begin(ChunkRenderListIterable lists,CameraTransform camera,boolean indexed,CallbackInfo ci){
        var manager=LumenShaderManager.INSTANCE;
        lumen$passLists.begin(lists,TerrainOptions.DRAW_LISTS&&ShadowRenderer.drawing==null&&(manager==null||manager.activeRenderer()==null));
    }
    @ModifyExpressionValue(method="prepare",at=@At(value="INVOKE",target="Lnet/caffeinemc/mods/sodium/client/gpu/device/batch/MultiDrawBatch;isEmpty()Z"))
    private boolean lumen$nonempty(boolean empty,@Local ChunkRenderList list,@Local TerrainRenderPass pass){
        if(!empty)lumen$passLists.add(list,pass);
        return empty;
    }
    @Inject(method="prepare",at=@At("RETURN"))
    private void lumen$finish(CallbackInfo ci){lumen$passLists.finish();}
    @ModifyVariable(method="render",at=@At("HEAD"),argsOnly=true)
    private ChunkRenderListIterable lumen$passLists(ChunkRenderListIterable lists,@Local(argsOnly=true) TerrainRenderPass pass){
        return TerrainOptions.DRAW_LISTS&&ShadowRenderer.drawing==null?lumen$passLists.forPass(lists,pass):lists;
    }
}
