package org.enyo.lumen.mixin.client;

import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderType.class)
public interface CrowdRenderTypeStateAccess {
    @Accessor("state") RenderSetup lumenCrowd$state();
}
