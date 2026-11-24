package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.*;
import java.util.function.Supplier;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.enyo.lumen.client.LumenShaderManager;
import org.enyo.lumen.client.render.GeometryStage;

/** Attaches pack outputs only to the native world effects passes. */
@Mixin(CommandEncoder.class)
public abstract class SpecialPassMixin {
    @WrapMethod(method="createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/blaze3d/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/blaze3d/systems/RenderPass;")
    private RenderPass lumen$effects(Supplier<String> label,GpuTextureView color,Optional<Vector4fc> clear,GpuTextureView depth,OptionalDouble clearDepth,Operation<RenderPass> original) {
        if(org.enyo.lumen.client.render.GeometryHooks.guiRendering())return original.call(label,color,clear,depth,clearDepth);
        var manager=LumenShaderManager.INSTANCE;var renderer=manager==null?null:manager.activeRenderer();
        if(renderer==null||org.enyo.lumen.client.render.ShadowRenderer.drawing!=null)return original.call(label,color,clear,depth,clearDepth);
        String name=label.get();GeometryStage stage=name.startsWith("Particles -")?GeometryStage.PARTICLE:name.equals("Clouds")?GeometryStage.CLOUD:name.equals("Weather Effect")?GeometryStage.WEATHER:null;
        if(renderer.legacyPack()&&name.equals("Particles - Translucent"))stage=GeometryStage.PARTICLE_TRANSLUCENT;
        int renderStage=-1;
        if(renderer.legacyPack()){
            if(Set.of("Sky disc","Sky dark","Stars","Sunrise sunset").contains(name)){stage=GeometryStage.SKY_BASIC;renderStage=org.enyo.lumen.client.pack.LegacyDrawPrograms.skyRenderStage(name);}
            else if(Set.of("Sky sun","Sky moon","End sky","End flash").contains(name)){stage=GeometryStage.SKY_TEXTURED;renderStage=org.enyo.lumen.client.pack.LegacyDrawPrograms.skyRenderStage(name);}
        }
        if(stage!=null&&renderer!=null&&org.enyo.lumen.client.render.ShadowRenderer.drawing==null) {
            var pass=renderer.specialPass(stage,renderStage,(CommandEncoder)(Object)this,label,color,clear,depth,clearDepth);if(pass!=null)return pass;
        }
        return original.call(label,color,clear,depth,clearDepth);
    }
}
