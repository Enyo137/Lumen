package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import org.enyo.lumen.client.render.LegacyTerrainStamp;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ModelBlockRenderer.class)
public abstract class LegacyTerrainStateMixin {
    @WrapMethod(method="tesselateBlock")
    private void lumen$sourceState(BlockQuadOutput output,float x,float y,float z,BlockAndTintGetter level,
            BlockPos pos,BlockState state,BlockStateModel model,long seed,Operation<Void> original){
        var previous=LegacyTerrainStamp.enter(state);
        try{original.call(output,x,y,z,level,pos,state,model,seed);}finally{LegacyTerrainStamp.restore(previous);}
    }
}
