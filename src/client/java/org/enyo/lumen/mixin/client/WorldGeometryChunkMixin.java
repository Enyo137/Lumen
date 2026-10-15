package org.enyo.lumen.mixin.client;

import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import org.enyo.lumen.client.render.WorldGeometryChanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientChunkCache.class)
abstract class WorldGeometryChunkMixin {
    @Shadow private ClientLevel level;
    @Inject(method="onLightUpdate",at=@At("HEAD"))
    private void lumen$light(LightLayer layer,SectionPos section,CallbackInfo ci){WorldGeometryChanges.section(level,section.x(),section.y(),section.z());}
    @Inject(method="drop",at=@At("HEAD"))
    private void lumen$unload(ChunkPos pos,CallbackInfo ci){WorldGeometryChanges.chunk(level,pos.x(),pos.z());}
}
