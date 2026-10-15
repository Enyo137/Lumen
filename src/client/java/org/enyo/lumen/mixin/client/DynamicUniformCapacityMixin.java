package org.enyo.lumen.mixin.client;
import net.minecraft.client.renderer.DynamicUniforms;
import org.enyo.lumen.client.render.VulkanPackRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
/** Reserve common world draw capacity before new entities or chunks need larger GPU buffers. */
@Mixin(DynamicUniforms.class)
public abstract class DynamicUniformCapacityMixin {
    @ModifyArgs(method="<init>",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/DynamicUniformStorage;<init>(Ljava/lang/String;II)V"))
    private void lumen$reserve(Args args){if(VulkanPackRenderer.isVulkan())args.set(2,2048);}
}
