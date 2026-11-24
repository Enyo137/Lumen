package org.enyo.lumen.mixin.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Each animation frame is filtered independently; nonstandard resource-pack mip semantics win.
 * Static plant sprites keep both mip chains (vanilla and coverage-corrected), so switching between a
 * pack that keeps authored mips and one that uses Lumen's coverage is an atlas re-upload of these few
 * sprites (VegetationAtlasSwap) instead of a full resource reload. Animated ones still need the reload.
 */
@Mixin(SpriteContents.class)
public abstract class VegetationMipMixin implements VegetationMipVariants {
    @Shadow @Final private Identifier name;
    @Shadow @Final private int width;
    @Shadow @Final private int height;
    @Shadow @Final private MipmapStrategy mipmapStrategy;
    @Shadow @Final private float alphaCutoffBias;
    @Shadow private NativeImage[] byMipLevel;
    @Unique private NativeImage[] lumen$vanillaMips, lumen$correctedMips;
    @Inject(method="increaseMipLevel",at=@At("RETURN"))
    private void lumen$coverage(int requested,CallbackInfo ci) {
        lumen$closeVariants();
        if(!VegetationOptions.coverage || !SmallPlants.sprite(name.getNamespace(),name.getPath()) || (mipmapStrategy!=MipmapStrategy.AUTO && mipmapStrategy!=MipmapStrategy.STRICT_CUTOUT) || alphaCutoffBias!=0 || byMipLevel.length<2)return;
        boolean animated=((SpriteContents)(Object)this).isAnimated();
        if(animated && !VegetationOptions.packCoverage)return;
        long started=System.nanoTime();
        NativeImage[] vanilla=animated?null:lumen$copy(byMipLevel);
        int levels=VegetationMipmaps.correct(byMipLevel,width,height);
        if(name.getPath().equals("block/oxeye_daisy"))VegetationDiagnostics.oxeyeMips.addAndGet(levels);
        if(vanilla!=null){
            if(levels==0){for(var image:vanilla)image.close();}
            else{
                lumen$vanillaMips=vanilla;lumen$correctedMips=lumen$copy(byMipLevel);
                if(!VegetationOptions.packCoverage)lumen$useMipVariant(false);
            }
        }
        VegetationDiagnostics.mipNanos.addAndGet(System.nanoTime()-started);
    }
    @Unique private static NativeImage[] lumen$copy(NativeImage[] source){
        var copy=new NativeImage[source.length];
        for(int i=0;i<source.length;i++)copy[i]=source[i].mappedCopy(java.util.function.IntUnaryOperator.identity());
        return copy;
    }
    @Override public NativeImage[] lumen$mipVariant(boolean corrected){return corrected?lumen$correctedMips:lumen$vanillaMips;}
    @Override public void lumen$useMipVariant(boolean corrected){
        var variant=lumen$mipVariant(corrected);
        if(variant==null||variant.length!=byMipLevel.length)return;
        for(int i=0;i<variant.length;i++)byMipLevel[i].copyFrom(variant[i]);
    }
    @Unique private void lumen$closeVariants(){
        if(lumen$vanillaMips!=null)for(var image:lumen$vanillaMips)image.close();
        if(lumen$correctedMips!=null)for(var image:lumen$correctedMips)image.close();
        lumen$vanillaMips=null;lumen$correctedMips=null;
    }
    @Inject(method="close",at=@At("HEAD"))
    private void lumen$closeMipVariants(CallbackInfo ci){lumen$closeVariants();}
}
