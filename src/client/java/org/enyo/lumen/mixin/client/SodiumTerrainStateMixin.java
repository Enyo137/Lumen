package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import org.enyo.lumen.client.render.LegacyTerrainStamp;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer",remap=false)
public abstract class SodiumTerrainStateMixin extends net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext {
    @org.spongepowered.asm.mixin.Unique private static final boolean lumen$vegetationSmoke=Boolean.getBoolean("lumen.vegetationSmokeTest");
    // Stamp at the actual quad submission, using the renderer's source state.
    // Model callbacks must not supply a neighbouring/nested model's ambient scope.
    @WrapMethod(method="bufferQuad")
    private void lumen$sourceState(net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl quad,float[] brightness,
            net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material material,Operation<Void> original){
        if(lumen$vegetationSmoke && state.is(net.minecraft.world.level.block.Blocks.OXEYE_DAISY) && org.enyo.lumen.client.render.VegetationDiagnostics.oxeyeMaterials.add(material.bits()))
            org.enyo.lumen.client.LumenClient.LOGGER.info("VEGETATION_MATERIAL oxeye: packed={}, mipped={}, alpha={}",material.bits(),material.mipped,material.alphaCutoff);
        var previous=LegacyTerrainStamp.enter(state);
        int previousPlant=org.enyo.lumen.client.render.PlantMaterialScope.bits();
        try{org.enyo.lumen.client.render.PlantMaterialScope.set(state,pos);original.call(quad,brightness,material);}finally{org.enyo.lumen.client.render.PlantMaterialScope.restore(previousPlant);LegacyTerrainStamp.restore(previous);}
    }
}
