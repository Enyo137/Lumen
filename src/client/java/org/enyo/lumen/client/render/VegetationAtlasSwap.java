package org.enyo.lumen.client.render;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;
import org.enyo.lumen.mixin.client.VegetationAtlasAccessor;
import org.lwjgl.system.MemoryUtil;

/**
 * Switches the block atlas's small-plant mips between vanilla and coverage-corrected in place.
 * Only those sprites change, so a full resource reload (every texture, model and sound, plus every
 * compiled pipeline) was far more work than needed. The upload repeats Minecraft 26.2's own
 * TextureAtlas.uploadInitialContents for just these sprites: each sprite's mips go to a temporary
 * texture, and ANIMATE_SPRITE_BLIT draws them into every atlas mip level with the sprite's padding.
 */
public final class VegetationAtlasSwap {
    private VegetationAtlasSwap() {}

    /** @return false when the atlas cannot be switched in place, so the caller must reload resources. */
    public static boolean apply(boolean corrected) {
        RenderSystem.assertOnRenderThread();
        if(!(Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS) instanceof TextureAtlas atlas))return false;
        var access=(VegetationAtlasAccessor)atlas;
        var targets=new ArrayList<TextureAtlasSprite>();
        for(var sprite:access.lumen$atlasSprites()) {
            var name=sprite.contents().name();
            if(!SmallPlants.sprite(name.getNamespace(),name.getPath()))continue;
            var variants=(VegetationMipVariants)sprite.contents();
            if(variants.lumen$mipVariant(corrected)!=null)targets.add(sprite);
            // An animated plant sprite was corrected (or not) at load time and has no variants here.
            else if(sprite.isAnimated())return false;
        }
        for(var sprite:targets)((VegetationMipVariants)sprite.contents()).lumen$useMipVariant(corrected);
        long started=System.nanoTime();
        if(!targets.isEmpty())upload(atlas,access,targets,corrected);
        VegetationDiagnostics.atlasSwaps.incrementAndGet();
        org.enyo.lumen.client.LumenClient.LOGGER.info("Lumen switched {} plant sprites to {} mipmaps in place ({} ms, no resource reload)",
            targets.size(),corrected?"coverage-corrected":"vanilla",(System.nanoTime()-started)/1_000_000.0);
        return true;
    }

    private static void upload(TextureAtlas atlas,VegetationAtlasAccessor access,java.util.List<TextureAtlasSprite> sprites,boolean corrected) {
        var device=RenderSystem.getDevice();
        int mipLevels=access.lumen$mipLevelCount(),maxMip=access.lumen$maxMipLevel();
        int uboSize=Mth.roundToward(SpriteContents.UBO_SIZE,device.getDeviceInfo().limits().minUniformOffsetAlignment());
        int spriteStride=uboSize*mipLevels;
        var sampler=RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST,true);
        var data=MemoryUtil.memAlloc(sprites.size()*spriteStride);
        var textures=new ArrayList<GpuTexture>();var views=new ArrayList<GpuTextureView[]>();
        try {
            for(int i=0;i<sprites.size();i++) {
                var sprite=sprites.get(i);
                sprite.uploadSpriteUbo(data,i*spriteStride,maxMip,access.lumen$width(),access.lumen$height(),uboSize);
                NativeImage[] mips=((VegetationMipVariants)sprite.contents()).lumen$mipVariant(corrected);
                var texture=device.createTexture(()->"Lumen vegetation "+sprite.contents().name(),
                    GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING,GpuFormat.RGBA8_UNORM,
                    sprite.contents().width(),sprite.contents().height(),1,mipLevels);
                textures.add(texture);
                var spriteViews=new GpuTextureView[mipLevels];
                for(int mip=0;mip<=maxMip&&mip<mips.length;mip++) {
                    device.createCommandEncoder().writeToTexture(texture,mips[mip],mip,0,0,0);
                    spriteViews[mip]=device.createTextureView(texture);
                }
                views.add(spriteViews);
            }
            try(var ubos=device.createBuffer(()->"Lumen vegetation sprite info",128,data)) {
                var targets=access.lumen$mipViews();
                for(int mip=0;mip<mipLevels;mip++) {
                    try(var pass=device.createCommandEncoder().createRenderPass(()->"Lumen vegetation mips",targets[mip],Optional.empty())) {
                        RenderSystem.bindDefaultUniforms(pass);
                        pass.setPipeline(RenderPipelines.ANIMATE_SPRITE_BLIT);
                        for(int i=0;i<sprites.size();i++) {
                            var view=views.get(i)[mip];if(view==null)continue;
                            pass.bindTexture("Sprite",view,sampler);
                            pass.setUniform("SpriteAnimationInfo",ubos.slice((long)i*spriteStride+(long)mip*uboSize,SpriteContents.UBO_SIZE));
                            pass.draw(6,1,0,0);
                        }
                    }
                }
            }
        } finally {
            for(var spriteViews:views)for(var view:spriteViews)if(view!=null)view.close();
            for(var texture:textures)texture.close();
            MemoryUtil.memFree(data);
        }
    }
}
