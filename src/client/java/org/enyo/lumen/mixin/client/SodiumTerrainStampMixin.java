package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.enyo.lumen.client.render.LegacyTerrainStamp;
import org.enyo.lumen.client.render.PlantMaterialScope;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Runs once per terrain quad on Sodium's mesh workers, so nothing here may allocate: a WrapMethod
 * boxed the pointer, both ints and the result into an Object[] for every quad.
 */
@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex",remap=false)
public abstract class SodiumTerrainStampMixin {
    /** The encoder writes one quad: four 20-byte vertices, and returns its pointer advanced past them. */
    private static final long QUAD_BYTES=4*20L;

    @ModifyVariable(method="lambda$getEncoder$0",at=@At("HEAD"),argsOnly=true,ordinal=0)
    private static int lumen$plantMaterial(int material){
        return material|PlantMaterialScope.bits();
    }

    // Each compressed position word leaves its top two bits unused: four vertices carry 16 bits.
    @ModifyReturnValue(method="lambda$getEncoder$0",at=@At("RETURN"))
    private static long lumen$sourceState(long end){
        int stamp=LegacyTerrainStamp.state();if(stamp==0)return end;
        long pointer=end-QUAD_BYTES;
        for(int i=0;i<4;i++){
            long address=pointer+i*20L;
            MemoryUtil.memPutInt(address,LegacyTerrainStamp.positionHi(MemoryUtil.memGetInt(address),stamp,i));
            MemoryUtil.memPutInt(address+4,LegacyTerrainStamp.positionLo(MemoryUtil.memGetInt(address+4),stamp,i));
        }
        return end;
    }
}
