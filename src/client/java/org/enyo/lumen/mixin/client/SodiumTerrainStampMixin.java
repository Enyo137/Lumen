package org.enyo.lumen.mixin.client;

import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import org.enyo.lumen.client.render.LegacyTerrainStamp;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex",remap=false)
public abstract class SodiumTerrainStampMixin {
    // Each compressed position word leaves its top two bits unused: four vertices carry 16 bits.
    @WrapMethod(method="lambda$getEncoder$0")
    private static long lumen$sourceState(long pointer,int material,ChunkVertexEncoder.Vertex[] vertices,int section,Operation<Long> original){
        // The encoder advances its pointer argument. Keep the original quad start in this wrapper.
        long end=original.call(pointer,material|org.enyo.lumen.client.render.PlantMaterialScope.bits(),vertices,section);
        int stamp=LegacyTerrainStamp.state();if(stamp==0)return end;
        for(int i=0;i<4;i++){
            long address=pointer+i*20L;
            MemoryUtil.memPutInt(address,LegacyTerrainStamp.positionHi(MemoryUtil.memGetInt(address),stamp,i));
            MemoryUtil.memPutInt(address+4,LegacyTerrainStamp.positionLo(MemoryUtil.memGetInt(address+4),stamp,i));
        }
        return end;
    }
}
