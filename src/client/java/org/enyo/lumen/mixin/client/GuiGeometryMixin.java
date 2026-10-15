package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.render.GuiRenderer;
import org.enyo.lumen.client.render.GeometryHooks;
import org.spongepowered.asm.mixin.Mixin;

/** GUI previews use the native item/entity paths without world submission tracking. */
@Mixin(GuiRenderer.class)
public abstract class GuiGeometryMixin {
    @WrapMethod(method="render")
    private void lumen$guiScope(Operation<Void> original){
        GeometryHooks.beginGui();
        try{original.call();}finally{GeometryHooks.endGui();}
    }
}
