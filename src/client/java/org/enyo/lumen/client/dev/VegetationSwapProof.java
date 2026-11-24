package org.enyo.lumen.client.dev;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.*;
import org.enyo.lumen.mixin.client.VegetationAtlasAccessor;

/**
 * GPU proof for VegetationAtlasSwap: switching modes in place must leave the block atlas holding exactly
 * the requested oxeye daisy mip chain (read back from the atlas texture), with no resource reload.
 */
public final class VegetationSwapProof {
    private VegetationSwapProof() {}
    public static void run(ClientGameTestContext context) {
        if(!VegetationOptions.coverage)return;
        int swapsBefore=VegetationDiagnostics.atlasSwaps.get();
        for(boolean corrected:new boolean[]{false,true,false,true})check(context,corrected);
        context.runOnClient(client->{if(!VegetationAtlasSwap.apply(VegetationOptions.packCoverage))throw new AssertionError("Restoring plant mipmaps failed");});
        if(VegetationDiagnostics.atlasSwaps.get()-swapsBefore!=5)throw new AssertionError("Plant mip switches fell back to resource reloads");
        org.enyo.lumen.client.LumenClient.LOGGER.info("LUMEN_VEGETATION_SWAP: PASS (oxeye mip 1 matched both variants after in-place switches)");
    }
    private static void check(ClientGameTestContext context,boolean corrected) {
        var done=new AtomicBoolean();var error=new AtomicReference<Throwable>();
        context.runOnClient(client->{
            var atlas=(TextureAtlas)client.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
            var sprite=atlas.getSprite(Identifier.withDefaultNamespace("block/oxeye_daisy"));
            var variants=(VegetationMipVariants)sprite.contents();
            var expected=variants.lumen$mipVariant(corrected);var other=variants.lumen$mipVariant(!corrected);
            if(expected==null||other==null||expected.length<2)throw new AssertionError("Oxeye daisy has no mip variants");
            if(!VegetationAtlasSwap.apply(corrected))throw new AssertionError("In-place plant mip switch was refused");
            var access=(VegetationAtlasAccessor)atlas;
            int x=Math.round(sprite.getU0()*access.lumen$width())>>1,y=Math.round(sprite.getV0()*access.lumen$height())>>1;
            int w=sprite.contents().width()>>1,h=sprite.contents().height()>>1;
            var image=expected[1];
            boolean differs=false;
            for(int py=0;py<h;py++)for(int px=0;px<w;px++)if((image.getPixel(px,py)>>>24)!=(other[1].getPixel(px,py)>>>24))differs=true;
            if(!differs)throw new AssertionError("Vanilla and corrected oxeye mips are identical; the proof would be vacuous");
            var device=RenderSystem.getDevice();
            var buffer=device.createBuffer(()->"Vegetation swap readback",GpuBuffer.USAGE_COPY_DST|GpuBuffer.USAGE_MAP_READ,w*h*4);
            device.createCommandEncoder().copyTextureToBuffer(atlas.getTexture(),buffer,0,()->{
                try(var mapped=buffer.map(true,false)) {
                    var data=mapped.data().order(ByteOrder.nativeOrder());
                    for(int py=0;py<h;py++)for(int px=0;px<w;px++) {
                        int actual=data.get((py*w+px)*4+3)&255,want=image.getPixel(px,py)>>>24;
                        if(actual!=want)throw new AssertionError("Atlas mip 1 alpha at "+px+","+py+" is "+actual+", expected "+want+" ("+(corrected?"corrected":"vanilla")+")");
                    }
                }catch(Throwable t){error.set(t);}finally{buffer.close();done.set(true);}
            },1,x,y,w,h);
        });
        context.waitFor(client->done.get(),400);
        if(error.get()!=null)throw new AssertionError(error.get());
    }
}
