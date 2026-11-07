package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.frontend.FrontendRenderPass;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(FrontendRenderPass.class)
public interface TerrainQueryPassAccessor {
    @Accessor("backend") RenderPassBackend lumen$queryBackend();
}
