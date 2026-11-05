package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.util.*;
import java.security.*;
import org.enyo.lumen.client.pack.NativeShaderPack;

/** Only mutually exclusive dimension renderers of one selection share this domain. */
public final class GpuResourceDomain {
    private record TextureKey(Object device,String role,int usage,GpuFormat format,int width,int height,int levels){}
    private final SharedResourcePool<Object,GpuTexture> textures=new SharedResourcePool<>(GpuTexture::close);
    private final SharedResourcePool<Object,PbrTextures> materials=new SharedResourcePool<>(PbrTextures::close);
    private final SharedResourcePool<Object,VulkanPackRenderer.StaticTexture> assets=new SharedResourcePool<>(VulkanPackRenderer.StaticTexture::close);
    private long reusedBytes;
    private long reusedAssets,reusedMaterials;
    private long requestedTextureBytes;
    /** Cumulative image payload requested from the API; excludes driver metadata and alignment. */
    public long requestedTextureBytes(){return requestedTextureBytes;}
    public long reusedBytes(){return reusedBytes;}
    public long reusedAssets(){return reusedAssets;}
    public long reusedMaterials(){return reusedMaterials;}
    SharedResourcePool<Object,GpuTexture>.Lease texture(String role,int usage,GpuFormat format,int width,int height,int levels){
        var device=RenderSystem.getDevice();
        var key=new TextureKey(device,role,usage,format,width,height,levels);
        int before=textures.size();
        var lease=textures.acquire(key,()->{
            var texture=device.createTexture("Lumen shared "+role,usage,format,width,height,1,levels);
            for(int mip=0;mip<levels;mip++)requestedTextureBytes+=(long)Math.max(1,width>>mip)*Math.max(1,height>>mip)*format.blockSize();
            return texture;
        });
        if(textures.size()==before)for(int mip=0;mip<levels;mip++)reusedBytes+=(long)Math.max(1,width>>mip)*Math.max(1,height>>mip)*format.blockSize();
        return lease;
    }
    SharedResourcePool<Object,VulkanPackRenderer.StaticTexture>.Lease asset(NativeShaderPack.Texture texture,java.util.function.Supplier<VulkanPackRenderer.StaticTexture> upload){
        int before=assets.size();
        var lease=assets.acquire(List.of(RenderSystem.getDevice(),digest(texture.png()),Objects.toString(texture.raw()),texture.linear(),texture.repeat()),upload);
        if(assets.size()==before)reusedAssets++;
        return lease;
    }
    SharedResourcePool<Object,PbrTextures>.Lease materials(NativeShaderPack pack){
        var spec=pack.materials();var content=new TreeMap<String,String>();
        for(var material:spec.entries().values())for(String asset:new String[]{material.normal(),material.specular()}){
            if(asset!=null&&pack.textures().containsKey(asset))content.put(asset,digest(pack.textures().get(asset).png()));
        }
        int before=materials.size();
        var lease=materials.acquire(List.of(RenderSystem.getDevice(),spec.entries(),spec.resourceTextures(),spec.mipmaps(),spec.linear(),spec.textureFormat(),content),()->new PbrTextures(pack));
        if(materials.size()==before)reusedMaterials++;
        return lease;
    }
    private static String digest(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
}
