package org.enyo.lumen.client.render;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Build-worker-local classification; no world scans or per-frame allocations. */
public final class PlantMaterialScope {
    private PlantMaterialScope() {}
    private static final class State {
        int bits;
        net.minecraft.world.level.block.Block block;
        boolean plant;
    }
    private static final ThreadLocal<State> BITS=ThreadLocal.withInitial(State::new);
    public static void set(BlockState state,BlockPos pos) {
        var local=BITS.get();
        if(local.block!=state.getBlock()){
            local.block=state.getBlock();
            local.plant=SmallPlants.block(state);
        }
        if(!local.plant){local.bits=0;return;}
        int hash=pos.getX()*73428767 ^ pos.getY()*912931 ^ pos.getZ()*438289;
        hash^=hash>>>16;
        local.bits=128|((hash&15)<<3);
    }
    public static int bits(){return BITS.get().bits;}
    public static void restore(int previous){BITS.get().bits=previous;}
}
