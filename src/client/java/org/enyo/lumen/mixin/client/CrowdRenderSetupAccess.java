package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.util.Map;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderSetup.class)
public interface CrowdRenderSetupAccess {
    @Accessor("pipeline") RenderPipeline lumenCrowd$pipeline();
    @Accessor("textures") Map<String, ?> lumenCrowd$textures();
}
