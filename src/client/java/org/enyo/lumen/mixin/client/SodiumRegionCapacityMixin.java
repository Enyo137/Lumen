package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = RenderRegion.class, remap = false)
public abstract class SodiumRegionCapacityMixin {
    @WrapOperation(method = "<init>", at = @At(value = "NEW",
            target = "()Lit/unimi/dsi/fastutil/objects/Reference2ReferenceOpenHashMap;"), require = 2, allow = 2)
    private Reference2ReferenceOpenHashMap<?, ?> lumen$sizeForTerrainPasses(Operation<Reference2ReferenceOpenHashMap<?, ?>> original) {
        // Both region maps are keyed by pass identity. Fastutil still grows for extra passes.
        return new Reference2ReferenceOpenHashMap<>(DefaultTerrainRenderPasses.ALL.length);
    }
}
