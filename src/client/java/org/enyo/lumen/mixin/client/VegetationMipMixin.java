package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Each animation frame is filtered independently; nonstandard resource-pack mip semantics win. */
@Mixin(SpriteContents.class)
public abstract class VegetationMipMixin {
    @Shadow @Final private Identifier name;
    @Shadow @Final private int width;
    @Shadow @Final private int height;
    @Shadow @Final private MipmapStrategy mipmapStrategy;
    @Shadow @Final private float alphaCutoffBias;
    @Shadow private NativeImage[] byMipLevel;
    @Inject(method="increaseMipLevel",at=@At("RETURN"))
    private void lumen$coverage(int requested,CallbackInfo ci) {
        if(!VegetationOptions.coverage || !VegetationOptions.packCoverage || !SmallPlants.sprite(name.getNamespace(),name.getPath()) || (mipmapStrategy!=MipmapStrategy.AUTO && mipmapStrategy!=MipmapStrategy.STRICT_CUTOUT) || alphaCutoffBias!=0 || byMipLevel.length<2)return;
        long started=System.nanoTime();
        int levels=VegetationMipmaps.correct(byMipLevel,width,height);
        if(name.getPath().equals("block/oxeye_daisy"))VegetationDiagnostics.oxeyeMips.addAndGet(levels);
        VegetationDiagnostics.mipNanos.addAndGet(System.nanoTime()-started);
    }
}
