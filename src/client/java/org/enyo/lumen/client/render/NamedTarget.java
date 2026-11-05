package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.ArrayList;
import java.util.List;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.joml.Vector4f;

/** Working images prevent feedback; history and proven single-image cases have explicit ownership. */
final class NamedTarget implements AutoCloseable {
    static final int STORAGE_USAGE=1<<20;
    final NativeShaderPack.Target spec;
    final int width, height, mipLevels;
    private final List<Image> images = new ArrayList<>();
    private int current;
    private Vector4f frameClear;
    private final Vector4f defaultClear;

    NamedTarget(String name, NativeShaderPack.Target spec, int sceneWidth, int sceneHeight) {
        this(name,spec,sceneWidth,sceneHeight,new GpuResourceDomain());
    }
    NamedTarget(String name,NativeShaderPack.Target spec,int sceneWidth,int sceneHeight,GpuResourceDomain resources) {
        this(name,spec,sceneWidth,sceneHeight,resources,"scene-target");
    }
    NamedTarget(String name,NativeShaderPack.Target spec,int sceneWidth,int sceneHeight,GpuResourceDomain resources,String role) {
        this(name,spec,sceneWidth,sceneHeight,resources,role,0);
    }
    NamedTarget(String name,NativeShaderPack.Target spec,int sceneWidth,int sceneHeight,GpuResourceDomain resources,String role,int extraUsage) {
        this(name,spec,sceneWidth,sceneHeight,resources,role,extraUsage,false);
    }
    NamedTarget(String name,NativeShaderPack.Target spec,int sceneWidth,int sceneHeight,GpuResourceDomain resources,String role,int extraUsage,boolean singleImage) {
        if(singleImage&&spec.history())throw new IllegalArgumentException("A history target requires separate storage");
        this.spec = spec;
        defaultClear = new Vector4f(spec.clear().get(0), spec.clear().get(1), spec.clear().get(2), spec.clear().get(3));
        width = spec.resolveWidth(sceneWidth); height = spec.resolveHeight(sceneHeight);
        mipLevels = spec.mipmaps() ? 32 - Integer.numberOfLeadingZeros(Math.min(width, height)) : 1;
        var device = RenderSystem.getDevice();
        try {
            for (int index = 0; index < (spec.history() ? 3 : singleImage ? 1 : 2); index++) {
                var lease = resources.texture(role+"/"+name+"/"+index,
                        GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST | extraUsage,
                        GpuFormat.valueOf(spec.format()), width, height, mipLevels);
                GpuTexture texture=lease.value();
                Image image = new Image(texture,lease);
                images.add(image);
                image.view = device.createTextureView(texture);
                for (int mip = 0; mip < mipLevels; mip++) image.mips.add(device.createTextureView(texture, mip, 1));
                // Views are immutable for this image's lifetime, including ping-pong/history swaps.
                // Cache descriptors, never the live passes or their command/descriptor storage.
                for (int mip = 1; mip < mipLevels; mip++) image.mipPasses.add(
                    com.mojang.renderpearl.api.commands.RenderPassDescriptor.builder(()->"Lumen mipmap")
                        .withColorAttachment(image.mips.get(mip))
                        .withRenderArea(new com.mojang.renderpearl.api.commands.RenderPass.RenderArea(0,0,Math.max(1,width>>mip),Math.max(1,height>>mip))).build());
            }
            reset(device.createCommandEncoder());
        } catch (RuntimeException exception) { close(); throw exception; }
    }

    Image current() { return images.get(current); }
    Image next() { return images.size()==1?current():images.get(current ^ 1); }
    Image history() { return images.get(2); }
    void flip() { if(images.size()>1)current ^= 1; }

    /** Level 0 of the current image changed; its mip chain is rebuilt before it is next sampled. */
    void invalidateMips() { if (mipLevels > 1) current().mipsStale = true; }
    boolean mipsStale() { return current().mipsStale; }
    void mipsGenerated() { current().mipsStale = false; }

    // A non-persistent target's finished image becomes history by swapping it with the old
    // history image when the next frame begins. The old history is cleared then anyway, and
    // deferring the swap keeps current() valid for readback between frames.
    private boolean historyPending;

    void reset(CommandEncoder encoder) {
        current = 0; historyPending = false;
        for (Image image : images) { encoder.clearColorTexture(image.texture, clearColor()); image.mipsStale = false; }
    }

    /** Original packs copy or fully overwrite next() before every write, so its clear can be skipped. */
    void beginFrame(CommandEncoder encoder, boolean clearNext) {
        if (historyPending) {
            var finished = images.get(current);
            images.set(current, images.get(2));
            images.set(2, finished);
            historyPending = false;
        }
        if (!spec.persistent()) {
            encoder.clearColorTexture(current().texture, clearColor());
            current().mipsStale = false;
            if (clearNext&&images.size()>1) { encoder.clearColorTexture(next().texture, clearColor()); next().mipsStale = false; }
        }
    }
    void beginFrame(CommandEncoder encoder) { beginFrame(encoder, true); }

    void saveHistory(CommandEncoder encoder) {
        if (!spec.history()) return;
        if (!spec.persistent()) { historyPending = true; return; }
        for (int mip = 0; mip < mipLevels; mip++) encoder.copyTextureToTexture(current().texture, history().texture,
                mip, 0, 0, 0, 0, width >> mip, height >> mip);
    }

    void frameClear(org.joml.Vector4fc color){if(frameClear==null)frameClear=new Vector4f(color);else frameClear.set(color);}
    private Vector4f clearColor() { return frameClear!=null?frameClear:defaultClear; }

    @Override public void close() {
        for (Image image : images) {
            image.mips.forEach(GpuTextureView::close);
            if (image.view != null) image.view.close();
            image.lease.close();
        }
        images.clear();
    }

    static final class Image {
        final GpuTexture texture;
        GpuTextureView view;
        final List<GpuTextureView> mips = new ArrayList<>();
        final List<com.mojang.renderpearl.api.commands.RenderPassDescriptor> mipPasses = new ArrayList<>();
        boolean mipsStale;
        final SharedResourcePool<Object,GpuTexture>.Lease lease;
        Image(GpuTexture texture,SharedResourcePool<Object,GpuTexture>.Lease lease) { this.texture = texture;this.lease=lease; }
    }
}
