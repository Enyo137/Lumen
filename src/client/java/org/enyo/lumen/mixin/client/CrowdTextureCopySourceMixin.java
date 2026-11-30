package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.textures.GpuTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin({DynamicTexture.class, ReloadableTexture.class})
public class CrowdTextureCopySourceMixin {
    @ModifyArg(method = "*", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/GpuDevice;createTexture(Ljava/util/function/Supplier;ILcom/mojang/blaze3d/GpuFormat;IIII)Lcom/mojang/blaze3d/textures/GpuTexture;"), index = 1)
    private int lumenCrowd$copySourceSupplier(int usage) { return usage | GpuTexture.USAGE_COPY_SRC; }

    @ModifyArg(method = "*", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/GpuDevice;createTexture(Ljava/lang/String;ILcom/mojang/blaze3d/GpuFormat;IIII)Lcom/mojang/blaze3d/textures/GpuTexture;"), index = 1)
    private int lumenCrowd$copySourceString(int usage) { return usage | GpuTexture.USAGE_COPY_SRC; }
}
