package org.enyo.lumen.client.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Vegetation never becomes a coarse solid cap; waterlogged plants use the fluid surface. */
public final class DistantSurface {
    private DistantSurface(){}
    public record Sample(double height,BlockState state,BlockPos position) { }
    public static Sample sample(ClientLevel level,LevelChunk chunk,int x,int z) {
        int top=chunk.getHeight(Heightmap.Types.WORLD_SURFACE,x&15,z&15);
        for(int y=top;y>=level.getMinY();y--){
            var pos=new BlockPos(x,y,z);var state=chunk.getBlockState(pos);
            if(state.isAir())continue;
            var fluid=state.getFluidState();
            if(!fluid.isEmpty())return new Sample(y+fluid.getHeight(level,pos),fluid.createLegacyBlock(),pos);
            if(!state.blocksMotion())continue;
            var shape=state.getCollisionShape(level,pos);
            double height=shape.isEmpty()?1:Math.min(1,shape.max(Direction.Axis.Y));
            return new Sample(y+height,state,pos);
        }
        return null;
    }
}
