package org.enyo.lumen.mixin.client;
import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(PipelineCache.class)
public interface PipelineCacheAccessor {
    @Accessor("shaderSource") ShaderSource lumen$shaderSource();
}
