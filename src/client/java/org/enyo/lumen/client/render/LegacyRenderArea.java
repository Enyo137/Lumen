package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.*;
import com.mojang.blaze3d.textures.GpuTextureView;

public final class LegacyRenderArea {
    private LegacyRenderArea() { }
    private static final ThreadLocal<RenderPass.RenderArea> ACTIVE=new ThreadLocal<>();
    public static RenderPass create(CommandEncoder encoder,RenderPassDescriptor descriptor){
        int width=descriptor.renderArea.width(),height=descriptor.renderArea.height();
        for(var attachment:descriptor.colorAttachments){width=Math.min(width,attachment.textureView().getWidth(0));height=Math.min(height,attachment.textureView().getHeight(0));}
        if(descriptor.depthAttachment!=null){width=Math.min(width,descriptor.depthAttachment.textureView().getWidth(0));height=Math.min(height,descriptor.depthAttachment.textureView().getHeight(0));}
        var area=new RenderPass.RenderArea(0,0,width,height);descriptor.withRenderArea(area);
        var previous=ACTIVE.get();ACTIVE.set(area);
        try{return encoder.createRenderPass(descriptor);}finally{if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);}
    }

    public static int validationExtent(GpuTextureView view,int mip,boolean width){
        int extent=width?view.getWidth(mip):view.getHeight(mip);
        var area=ACTIVE.get();if(area==null)return extent;
        int required=width?area.width():area.height();
        if(extent<required)throw new IllegalArgumentException("Attachment is smaller than the legacy render area");
        return required;
    }
}
