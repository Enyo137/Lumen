package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import java.util.Optional;
import org.enyo.lumen.client.render.TranslucentShader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lift the graphics-API guard only for explicitly scoped Lumen Vulkan builds. */
@Mixin(RenderPipeline.Builder.class)
public abstract class IndependentBlendMixin {
    @WrapOperation(method="build",at=@At(value="INVOKE",target="Ljava/util/Optional;equals(Ljava/lang/Object;)Z"))
    private boolean lumen$independent(Optional<?> blend,Object previous,Operation<Boolean> original) {
        return TranslucentShader.independentBlendBuild()||original.call(blend,previous);
    }
}
