package org.enyo.lumen.mixin.client;

import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Lets loaded and downloaded textures (player skins among them) be the source of a GPU texture
 * copy, so a skin can be copied into the instancing atlas without reading pixels back. Adds only
 * the COPY_SRC permission bit; contents, format and sampling are unchanged.
 */
@Mixin({DynamicTexture.class, ReloadableTexture.class})
public class CrowdTextureCopySourceMixin {
    @ModifyArg(method = "*", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createTexture(Ljava/util/function/Supplier;ILcom/mojang/renderpearl/api/GpuFormat;IIII)Lcom/mojang/renderpearl/api/textures/GpuTexture;"), index = 1)
    private int lumenCrowd$copySourceSupplier(int usage) { return usage | GpuTexture.USAGE_COPY_SRC; }

    @ModifyArg(method = "*", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createTexture(Ljava/lang/String;ILcom/mojang/renderpearl/api/GpuFormat;IIII)Lcom/mojang/renderpearl/api/textures/GpuTexture;"), index = 1)
    private int lumenCrowd$copySourceString(int usage) { return usage | GpuTexture.USAGE_COPY_SRC; }
}
