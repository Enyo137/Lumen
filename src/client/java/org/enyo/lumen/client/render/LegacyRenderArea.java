package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTextureView;

/** OpenGL framebuffers render within the intersection of differently sized attachments. */
public final class LegacyRenderArea {
    private LegacyRenderArea() { }
    private static final ThreadLocal<RenderPass.RenderArea> ACTIVE=new ThreadLocal<>();
    /** The descriptor with its render area clamped to the smallest attachment. */
    public static RenderPassDescriptor intersect(RenderPassDescriptor descriptor){
        int width=descriptor.renderArea().width(),height=descriptor.renderArea().height();
        for(var attachment:descriptor.colorAttachments())if(attachment!=null){width=Math.min(width,attachment.textureView().getWidth(0));height=Math.min(height,attachment.textureView().getHeight(0));}
        var depth=descriptor.depthAttachment();
        if(depth!=null){width=Math.min(width,depth.textureView().getWidth(0));height=Math.min(height,depth.textureView().getHeight(0));}
        return new RenderPassDescriptor(descriptor.label(),descriptor.colorAttachments(),depth,new RenderPass.RenderArea(0,0,width,height));
    }
    public static RenderPass create(CommandEncoder encoder,RenderPassDescriptor.Builder builder){
        var descriptor=intersect(builder.build());
        var previous=ACTIVE.get();ACTIVE.set(descriptor.renderArea());
        try{return encoder.createRenderPass(descriptor);}finally{if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);}
    }
    /** Only the facade's equal-size check is relaxed; actual Vulkan views stay intact. */
    public static int validationExtent(GpuTextureView view,int mip,boolean width){
        int extent=width?view.getWidth(mip):view.getHeight(mip);
        var area=ACTIVE.get();if(area==null)return extent;
        int required=width?area.width():area.height();
        if(extent<required)throw new IllegalArgumentException("Attachment is smaller than the legacy render area");
        return required;
    }
}
