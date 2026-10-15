package org.enyo.lumen.mixin.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.enyo.lumen.client.render.WorldGeometryChanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class WorldGeometryChangesMixin {
    @Inject(method="setBlocksDirty",at=@At("HEAD"))
    private void lumen$block(BlockPos pos,net.minecraft.world.level.block.state.BlockState oldState,net.minecraft.world.level.block.state.BlockState newState,CallbackInfo ci){
        WorldGeometryChanges.section((ClientLevel)(Object)this,pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4);
    }
    @Inject(method="sendBlockUpdated",at=@At("HEAD"))
    private void lumen$updated(BlockPos pos,net.minecraft.world.level.block.state.BlockState oldState,net.minecraft.world.level.block.state.BlockState newState,int flags,CallbackInfo ci){WorldGeometryChanges.section((ClientLevel)(Object)this,pos.getX()>>4,pos.getY()>>4,pos.getZ()>>4);}
    @Inject(method="onChunkLoaded",at=@At("HEAD"))
    private void lumen$chunk(ChunkPos pos,CallbackInfo ci){WorldGeometryChanges.chunk((ClientLevel)(Object)this,pos.x(),pos.z());}
    @Inject(method="setSectionDirtyWithNeighbors",at=@At("HEAD"))
    private void lumen$section(int x,int y,int z,CallbackInfo ci){if(WorldGeometryChanges.tracking())for(int dz=-1;dz<=1;dz++)for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)WorldGeometryChanges.section((ClientLevel)(Object)this,x+dx,y+dy,z+dz);}
    @Inject(method="setSectionRangeDirty",at=@At("HEAD"))
    private void lumen$range(int minX,int minY,int minZ,int maxX,int maxY,int maxZ,CallbackInfo ci){if(WorldGeometryChanges.tracking())for(int z=minZ;z<=maxZ;z++)for(int y=minY;y<=maxY;y++)for(int x=minX;x<=maxX;x++)WorldGeometryChanges.section((ClientLevel)(Object)this,x,y,z);}
}
