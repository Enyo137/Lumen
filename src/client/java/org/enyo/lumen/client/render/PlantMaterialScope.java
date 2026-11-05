package org.enyo.lumen.client.render;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Build-worker-local classification; no world scans or per-frame allocations. */
public final class PlantMaterialScope {
    private PlantMaterialScope() {}
    private static final ThreadLocal<int[]> BITS=ThreadLocal.withInitial(()->new int[1]);
    public static void set(BlockState state,BlockPos pos) {
        int hash=pos.getX()*73428767 ^ pos.getY()*912931 ^ pos.getZ()*438289;
        hash^=hash>>>16;
        BITS.get()[0]=SmallPlants.block(state)?128|((hash&15)<<3):0;
    }
    public static int bits(){return BITS.get()[0];}
    public static void restore(int previous){BITS.get()[0]=previous;}
}
