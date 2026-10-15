package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.backend.vulkan.*;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;
import org.enyo.lumen.mixin.client.VulkanCommandsAccessor;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import static org.lwjgl.vulkan.VK10.*;

/** Native sampled volumes keep the normal Minecraft descriptor and retirement paths. */
public final class RawTextureUpload {
    private static final ThreadLocal<NativeShaderPack.RawTexture> CREATING=new ThreadLocal<>();
    private RawTextureUpload(){}
    public static NativeShaderPack.RawTexture creating(){return CREATING.get();}
    public record Uploaded(GpuTexture texture,GpuTextureView view){}
    public static Uploaded upload(String name,NativeShaderPack.Texture asset){
        var spec=asset.raw();if(spec==null)throw new IllegalArgumentException("Expected a raw texture");
        var frontend=RenderSystem.getDevice();var device=(VulkanDevice)((GpuDeviceAccessor)frontend).lumen$getBackend();
        try(var stack=MemoryStack.stackPush()){
            var properties=VkPhysicalDeviceProperties.calloc(stack);vkGetPhysicalDeviceProperties(device.vkDevice().getPhysicalDevice(),properties);
            int limit=switch(spec.dimensions()){case 1->properties.limits().maxImageDimension1D();case 2->properties.limits().maxImageDimension2D();default->properties.limits().maxImageDimension3D();};
            if(Math.max(spec.width(),Math.max(spec.height(),spec.depth()))>limit)throw new IllegalArgumentException("Raw texture exceeds GPU dimension limit: "+name);
            var supported=VkFormatProperties.calloc(stack);vkGetPhysicalDeviceFormatProperties(device.vkDevice().getPhysicalDevice(),VulkanConst.toVk(GpuFormat.valueOf(spec.format())),supported);
            int required=VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT|(asset.linear()?VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT:0);
            if((supported.optimalTilingFeatures()&required)!=required)throw new IllegalArgumentException("GPU cannot sample raw texture format: "+spec.format());
        }
        GpuTexture texture=null;GpuTextureView view=null;
        try{
            CREATING.set(spec);
            try{texture=frontend.createTexture("Lumen raw "+name,GpuTexture.USAGE_TEXTURE_BINDING|GpuTexture.USAGE_COPY_DST,GpuFormat.valueOf(spec.format()),spec.width(),spec.height(),1,1);view=frontend.createTextureView(texture);}
            finally{CREATING.remove();}
            byte[] content=asset.png();var bytes=java.nio.ByteBuffer.allocateDirect(content.length).put(content).flip();
            try(var staging=frontend.createBuffer(()->"Lumen raw upload "+name,GpuBuffer.USAGE_COPY_SRC|GpuBuffer.USAGE_COPY_DST,content.length);var stack=MemoryStack.stackPush()){
                frontend.createCommandEncoder().writeToBuffer(staging.slice(),bytes);
                var commands=((VulkanCommandsAccessor)device.createCommandEncoder()).lumen$commands();
                var before=VkMemoryBarrier.calloc(1,stack).sType$Default().srcAccessMask(VK_ACCESS_MEMORY_WRITE_BIT).dstAccessMask(VK_ACCESS_TRANSFER_READ_BIT|VK_ACCESS_TRANSFER_WRITE_BIT);
                vkCmdPipelineBarrier(commands,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_TRANSFER_BIT,0,before,null,null);
                var region=VkBufferImageCopy.calloc(1,stack);region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);region.imageExtent().set(spec.width(),spec.height(),spec.depth());
                vkCmdCopyBufferToImage(commands,((VulkanGpuBuffer)staging).vkBuffer(),((VulkanGpuTexture)texture).vkImage(),VK_IMAGE_LAYOUT_GENERAL,region);
                var after=VkMemoryBarrier.calloc(1,stack).sType$Default().srcAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT).dstAccessMask(VK_ACCESS_SHADER_READ_BIT);
                vkCmdPipelineBarrier(commands,VK_PIPELINE_STAGE_TRANSFER_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,after,null,null);
            }
            return new Uploaded(texture,view);
        }catch(RuntimeException|Error error){if(view!=null)view.close();if(texture!=null)texture.close();throw error;}
    }
}
