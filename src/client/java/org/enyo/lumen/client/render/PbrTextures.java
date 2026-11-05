package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.*;import com.mojang.renderpearl.api.commands.*;import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.textures.*;
import java.io.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.PbrAtlasAccessor;

/** Companion images use the actual stitched albedo rectangles, never atlas-order IDs. */
public final class PbrTextures implements AutoCloseable {
    private static final long BUDGET = 512L * 1024 * 1024;
    private final NativeShaderPack pack;
    private final Map<GpuTextureView, Maps> maps = new IdentityHashMap<>();
    private Maps fallback;
    private GpuTextureView blockAtlas;
    private long bytes;
    private final List<Animation> animations=new ArrayList<>();
    private long animationScratchBytes;
    private static final long ANIMATION_SCRATCH_BUDGET=16L*1024*1024;
    private record Pending(Identifier source,AbstractTexture texture,GpuTextureView view){}
    private final ArrayDeque<Pending> preparation=new ArrayDeque<>();
    private final Set<GpuTextureView> queued=Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean loadedQueued;
    private boolean initiallyPrepared;
    boolean preparationComplete(){return pack.legacy()==null||initiallyPrepared;}
    public PbrTextures(NativeShaderPack pack) { this.pack = pack; }

    public void beginFrame() {
        var blocks = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        var current = blocks.getTextureView();
        if (blockAtlas != null && blockAtlas != current) clear();
        blockAtlas = current;
        if(pack.legacy()==null)prepare(TextureAtlas.LOCATION_BLOCKS, blocks);
        else {
            if(!loadedQueued){loadedQueued=true;request(TextureAtlas.LOCATION_BLOCKS,blocks);new HashMap<>(((org.enyo.lumen.mixin.client.TextureManagerAccessor)Minecraft.getInstance().getTextureManager()).lumen$loadedTextures()).forEach(this::request);}
            if(!preparation.isEmpty()){
                var next=preparation.removeFirst();queued.remove(next.view);
                // A registered texture can release or replace its view after enqueue.
                // Draw-time requests will prepare the replacement once it exists.
                if(view(next.texture)==next.view&&!next.view.isClosed())prepare(next.source,next.texture);
            }
            if(preparation.isEmpty())initiallyPrepared=true;
        }
        animations.forEach(Animation::update);
    }
    private static GpuTextureView view(AbstractTexture texture){return ((org.enyo.lumen.mixin.client.AbstractTextureAccessor)texture).lumen$textureView();}
    public void request(Identifier source,AbstractTexture texture){var current=view(texture);if(current==null||current.isClosed()||maps.containsKey(current)||!queued.add(current))return;preparation.add(new Pending(source,texture,current));}

    public void prepare(Identifier source, AbstractTexture albedo) {
        var view = albedo.getTextureView();
        if (maps.containsKey(view)) return;
        try {
            ensureFallback();
            int width = view.getWidth(0), height = view.getHeight(0);
            int levels=pack.materials().mipmaps()?(albedo instanceof TextureAtlas?view.mipLevels():32-Integer.numberOfLeadingZeros(Math.max(width,height))):1;
            long cost = (long)width * height * (levels>1?15:12);
            if (albedo instanceof TextureAtlas atlas) {
                var sprites = ((PbrAtlasAccessor)atlas).lumen$sprites();
                var pending=new ArrayList<Animation>();
                Images images=null;
                try {
                    for (var sprite : sprites) {
                        var id = sprite.contents().name();
                        var material = pack.materials().entries().get(id.toString());
                        try (var normal = image(id, material == null ? null : material.normal(), "_n");
                             var specular = image(id, material == null ? null : material.specular(), "_s")) {
                            if (material == null && normal == null && specular == null) continue;
                            if(images==null){checkBudget(source,width,height,cost);images=new Images(width,height);}
                            int w = sprite.contents().width(), h = sprite.contents().height();
                            validateAspect(normal,w,h,id,sprite.contents().isAnimated()); validateAspect(specular,w,h,id,sprite.contents().isAnimated());
                            // getX/getY include the mip gutter. UV0 identifies the actual image interior.
                            int x = Math.round(sprite.getU0()*width), y = Math.round(sprite.getV0()*height);
                            paint(images,x,y,w,h,material == null ? 0 : material.id(),normal,specular);
                            int padding=x-sprite.getX();pad(images.ids,x,y,w,h,padding);pad(images.normal,x,y,w,h,padding);pad(images.specular,x,y,w,h,padding);
                            if(sprite.contents().isAnimated()&&(animated(normal,w,h)||animated(specular,w,h)))pending.add(new Animation(sprite.contents(),x,y,w,h,padding,copy(normal),copy(specular),pack.materials().textureFormat().equals("labpbr")));
                        }
                    }
                    var uploaded=images!=null?upload(source.toString(),images,levels):fallback;maps.put(view,uploaded);
                    pending.forEach(animation->{animation.maps=uploaded;animations.add(animation);});
                    pending.clear();
                }finally{if(images!=null)images.close();pending.forEach(Animation::close);}
            } else {
                var material = pack.materials().entries().get(source.toString());
                try (var normal = image(source, material == null ? null : material.normal(), "_n");
                     var specular = image(source, material == null ? null : material.specular(), "_s")) {
                    if (material == null && normal == null && specular == null) { maps.put(view,fallback); return; }
                    checkBudget(source,width,height,cost);
                    validateAspect(normal,width,height,source,false); validateAspect(specular,width,height,source,false);
                    try (var images = new Images(width,height)) {
                        paint(images,0,0,width,height,material == null ? 0 : material.id(),normal,specular);
                        maps.put(view,upload(source.toString(),images,levels));
                    }
                }
            }
        } catch (IOException e) { throw new IllegalStateException("Could not prepare PBR material textures: " + e.getMessage(), e); }
    }
    private void checkBudget(Identifier source,int width,int height,long cost)throws IOException{if(width>8192||height>8192||cost>BUDGET-bytes)throw new IOException("PBR companions exceed the 512 MiB allocation budget: "+source);}

    private void ensureFallback() {
        if (fallback == null) try (var images = new Images(1,1)) { fallback = upload("unmapped",images,1); }
    }
    private NativeImage image(Identifier source, String asset, String suffix) throws IOException {
        if (asset != null) {
            // Caller owns the decoded image. Pack bytes are immutable and already size-validated.
            return NativeImage.read(new ByteArrayInputStream(pack.textures().get(asset).png()));
        }
        if (!pack.materials().resourceTextures()) return null;
        String path = source.getPath();
        path = path.startsWith("textures/") ? path : "textures/" + path + ".png";
        if (!path.endsWith(".png")) return null;
        var resource = Minecraft.getInstance().getResourceManager().getResource(
                Identifier.fromNamespaceAndPath(source.getNamespace(),path.substring(0,path.length()-4)+suffix+".png"));
        if (resource.isEmpty()) return null;
        try (var stream = resource.get().open()) {
            byte[] png = stream.readNBytes(16 * 1024 * 1024 + 1);
            if (png.length > 16 * 1024 * 1024 || png.length < 24) throw new IOException("Invalid or oversized PBR PNG: " + source);
            var header = java.nio.ByteBuffer.wrap(png).order(java.nio.ByteOrder.BIG_ENDIAN);
            int w = header.getInt(16), h = header.getInt(20);
            if (w < 1 || h < 1 || w > 8192 || h > 8192 || (long)w*h > 16*1024*1024) throw new IOException("PBR PNG dimensions exceed limits: " + source);
            return NativeImage.read(new ByteArrayInputStream(png));
        }
    }
    private static void validateAspect(NativeImage map,int width,int height,Identifier source,boolean animated) throws IOException {
        if (map != null && (long)map.getWidth()*height != (long)map.getHeight()*width && !(animated&&map.getWidth()%width==0&&map.getHeight()%height==0)) {
            throw new IOException("PBR map must match the albedo aspect ratio or contain whole animation frames: " + source);
        }
    }
    public static int encodeId(int id,int flags) {
        return (flags<<24) | ((id & 255)<<16) | (id & 0xff00) | ((id>>>16)&255);
    }
    public static void paint(Images images,int x,int y,int width,int height,int id,NativeImage normal,NativeImage specular) {
        int flags = (normal == null ? 0 : 1) | (specular == null ? 0 : 2);
        images.ids.fillRect(x,y,width,height,encodeId(id,flags));
        if (normal != null) resample(normal,images.normal,x,y,width,height);
        if (specular != null) resample(specular,images.specular,x,y,width,height);
    }
    private static void resample(NativeImage source,NativeImage destination,int x,int y,int width,int height) {
        for(int dy=0;dy<height;dy++) for(int dx=0;dx<width;dx++) {
            int sx = Math.min(source.getWidth()-1, (int)((long)dx*source.getWidth()/width));
            int sy = Math.min(source.getHeight()-1,(int)((long)dy*source.getHeight()/height));
            destination.setPixel(x+dx,y+dy,source.getPixel(sx,sy));
        }
    }
    private Maps upload(String name,Images images,int levels) {
        var result = new Maps();
        try {
            result.id = uploadImage(name+" material IDs",images.ids,1,false);
            result.normal = uploadImage(name+" normals",images.normal,levels,false);
            result.specular = uploadImage(name+" specular",images.specular,levels,pack.materials().textureFormat().equals("labpbr"));
            bytes += (long)images.ids.getWidth()*images.ids.getHeight()*(levels>1?15:12);
            return result;
        } catch (RuntimeException e) { result.close(); throw e; }
    }
    private Image uploadImage(String name,NativeImage image,int levels,boolean labSpecular) {
        var device = RenderSystem.getDevice();
        var result = new Image();
        try {
            result.texture = device.createTexture("Lumen PBR "+name,GpuTexture.USAGE_COPY_SRC|GpuTexture.USAGE_COPY_DST|GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM,image.getWidth(),image.getHeight(),1,levels);
            result.view = device.createTextureView(result.texture);
            device.createCommandEncoder().writeToTexture(result.texture,image);
            NativeImage previous=image;
            try{for(int level=1;level<levels;level++){
                var next=PbrMipmaps.downsample(previous,labSpecular);if(previous!=image)previous.close();previous=next;
                device.createCommandEncoder().writeToTexture(result.texture,next,level,0,0,0);
            }}finally{if(previous!=image)previous.close();}
            return result;
        } catch(RuntimeException e) { result.close(); throw e; }
    }
    public void bind(RenderPass pass,GpuTextureView albedo) {
        var material = maps.getOrDefault(albedo,fallback);
        if (material == null) throw new IllegalStateException("PBR textures were not prepared before drawing.");
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        pass.setUniform("LumenMaterialTexture",material.id.view,sampler);
        var filtered=RenderSystem.getSamplerCache().getClampToEdge(pack.materials().linear()?FilterMode.LINEAR:FilterMode.NEAREST,material.normal.view.mipLevels()>1);
        pass.setUniform("LumenNormalTexture",material.normal.view,filtered);
        // LabPBR's metal/porosity/emission categories must not become invented values.
        var specular=pack.materials().textureFormat().equals("labpbr")?RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST,material.specular.view.mipLevels()>1):filtered;
        pass.setUniform("LumenSpecularTexture",material.specular.view,specular);
    }
    public GpuTextureView atlasView(String source){
        if(source.equals("BlockAtlas")){if(blockAtlas==null||blockAtlas.isClosed())throw new IllegalStateException("Block atlas is not initialized");return blockAtlas;}
        var material=maps.getOrDefault(blockAtlas,fallback);if(material==null)throw new IllegalStateException("PBR atlas is not initialized");
        return source.equals("NormalAtlas")?material.normal.view:material.specular.view;
    }
    /** Diagnostic GPU readback paired with the exact native animation frame uploaded. */
    public void readAnimatedSample(Identifier sprite,java.util.function.BiConsumer<PbrAnimationClock.Frame,Throwable> callback) {
        var animation=animations.stream().filter(a->a.sprite.name().equals(sprite)).findFirst().orElseThrow(()->new IllegalStateException("Animated companions absent: "+sprite));
        var frame=animation.previous;var remaining=new java.util.concurrent.atomic.AtomicInteger();var error=new java.util.concurrent.atomic.AtomicReference<Throwable>();
        for(boolean normal:new boolean[]{true,false}) {
            var output=normal?animation.normalFrame:animation.specularFrame;
            if(output==null)continue;
            var resource=normal?animation.maps.normal:animation.maps.specular;var texture=resource.texture;
            NativeImage mip=output;
            try{for(int level=0;level<resource.view.mipLevels();level++){
            remaining.incrementAndGet();int expected=mip.getPixel(0,0);final int checkedLevel=level;
            var read=RenderSystem.getDevice().createBuffer(()->"Lumen animated PBR probe",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ,4);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(texture,read,0,()->{
                try(var mapped=read.map(true,false)){
                    var b=mapped.data();int actual=((b.get(3)&255)<<24)|((b.get(0)&255)<<16)|((b.get(1)&255)<<8)|(b.get(2)&255);
                    if(actual!=expected)throw new AssertionError("Animated companion mip "+checkedLevel+" upload mismatch: "+Integer.toHexString(actual)+" != "+Integer.toHexString(expected));
                }catch(Throwable failure){error.set(failure);}finally{read.close();if(remaining.decrementAndGet()==0)callback.accept(frame,error.get());}
            },level,animation.x>>level,animation.y>>level,1,1);
            if(level+1<resource.view.mipLevels()){var next=PbrMipmaps.downsample(mip,!normal&&pack.materials().textureFormat().equals("labpbr"));if(mip!=output)mip.close();mip=next;}
            }}finally{if(mip!=output)mip.close();}
        }
    }
    private void clear() {
        preparation.clear();queued.clear();loadedQueued=false;initiallyPrepared=false;
        animations.forEach(Animation::close);animations.clear();
        new HashSet<>(maps.values()).forEach(Maps::close);
        if(fallback != null && !maps.containsValue(fallback)) fallback.close();
        maps.clear(); fallback=null; bytes=0;
    }
    @Override public void close() { clear(); blockAtlas=null; }
    public static final class Images implements AutoCloseable {
        public final NativeImage ids,normal,specular;
        public Images(int width,int height) {
            ids=new NativeImage(width,height,false); normal=new NativeImage(width,height,false); specular=new NativeImage(width,height,false);
            ids.fillRect(0,0,width,height,0); normal.fillRect(0,0,width,height,0xff8080ff); specular.fillRect(0,0,width,height,0);
        }
        @Override public void close() { ids.close(); normal.close(); specular.close(); }
    }
    private static final class Image implements AutoCloseable {
        GpuTexture texture; GpuTextureView view;
        @Override public void close() { if(view!=null)view.close();if(texture!=null)texture.close(); }
    }
    private static final class Maps implements AutoCloseable {
        Image id,normal,specular;
        @Override public void close() { if(id!=null)id.close();if(normal!=null)normal.close();if(specular!=null)specular.close(); }
    }
    private static boolean animated(NativeImage image,int w,int h){return image!=null&&(long)image.getWidth()*h!=(long)image.getHeight()*w&&image.getWidth()%w==0&&image.getHeight()%h==0;}
    private static NativeImage copy(NativeImage image){if(image==null)return null;var out=new NativeImage(image.getWidth(),image.getHeight(),false);for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)out.setPixel(x,y,image.getPixel(x,y));return out;}
    private static void pad(NativeImage image,int x,int y,int w,int h,int padding){
        for(int py=Math.max(0,y-padding);py<Math.min(image.getHeight(),y+h+padding);py++)for(int px=Math.max(0,x-padding);px<Math.min(image.getWidth(),x+w+padding);px++)
            if(px<x||px>=x+w||py<y||py>=y+h)image.setPixel(px,py,image.getPixel(Math.clamp(px,x,x+w-1),Math.clamp(py,y,y+h-1)));
    }
    private final class Animation implements AutoCloseable {
        // At most one working chain and one gutter chain per companion, independent of frame count.
        final java.util.Map<Image,NativeImage[]> mipScratch=new java.util.IdentityHashMap<>(),paddingScratch=new java.util.IdentityHashMap<>();
        final java.util.Map<Image,PbrAnimationClock.Frame> drawn=new java.util.IdentityHashMap<>();
        long scratchBytes;
        final SpriteContents sprite;final int x,y,w,h,padding;final NativeImage normal,specular,normalFrame,specularFrame;final boolean labPbr;
        Maps maps;PbrAnimationClock.Frame previous;
        Animation(SpriteContents sprite,int x,int y,int w,int h,int padding,NativeImage normal,NativeImage specular,boolean labPbr) {
            this.sprite=sprite;this.x=x;this.y=y;this.w=w;this.h=h;this.padding=padding;this.normal=normal;this.specular=specular;this.labPbr=labPbr;
            normalFrame=normal==null?null:new NativeImage(w,h,false);specularFrame=specular==null?null:new NativeImage(w,h,false);
        }
        void update() {
            var frame=PbrAnimationClock.frame(sprite);if(frame.equals(previous))return;previous=frame;
            draw(normal,normalFrame,maps.normal,frame,false);draw(specular,specularFrame,maps.specular,frame,labPbr);
        }
        void draw(NativeImage source,NativeImage output,Image target,PbrAnimationClock.Frame frame,boolean labSpecular) {
            if(source==null)return;
            boolean animated=animated(source,w,h);int columns=animated?source.getWidth()/w:1,count=animated?columns*(source.getHeight()/h):1;
            if(animated&&(frame.current()>=count||frame.next()>=count))throw new IllegalStateException("Companion animation lacks albedo frame: "+sprite.name());
            int current=animated?frame.current():0,next=animated?frame.next():0;
            var old=drawn.get(target);
            if(old!=null&&(!animated||labSpecular&&old.current()==frame.current()))return;
            for(int dy=0;dy<h;dy++)for(int dx=0;dx<w;dx++) {
                int sx=animated?dx:dx*source.getWidth()/w,sy=animated?dy:dy*source.getHeight()/h;
                int a=source.getPixel(current%columns*w+sx,current/columns*h+sy),b=source.getPixel(next%columns*w+sx,next/columns*h+sy),result=0;
                if(labSpecular)result=a;
                else for(int shift=0;shift<32;shift+=8)result|=Math.round(((a>>>shift)&255)*(1-frame.fraction())+((b>>>shift)&255)*frame.fraction())<<shift;
                output.setPixel(dx,dy,result);
            }
            int levels=target.view.mipLevels();
            boolean cached=mipScratch.containsKey(target);
            if(!cached){
                long required=0;int mw=w,mh=h;
                for(int level=0;level<levels;level++){int gutter=padding>>level;required+=4L*(mw+2*gutter)*(mh+2*gutter)+(level==0?0:4L*mw*mh);mw=Math.max(1,mw/2);mh=Math.max(1,mh/2);}
                if(required<=ANIMATION_SCRATCH_BUDGET-animationScratchBytes){
                    animationScratchBytes+=required;scratchBytes+=required;cached=true;
                    mipScratch.put(target,new NativeImage[levels]);paddingScratch.put(target,new NativeImage[levels]);
                }
            }
            var mips=cached?mipScratch.get(target):new NativeImage[levels];
            var pads=cached?paddingScratch.get(target):new NativeImage[levels];
            NativeImage previous=output;
            try{for(int level=0;level<levels;level++){
                int gutter=padding>>level;
                if(pads[level]==null)pads[level]=new NativeImage(previous.getWidth()+2*gutter,previous.getHeight()+2*gutter,false);
                var padded=pads[level];
                    for(int py=0;py<padded.getHeight();py++)for(int px=0;px<padded.getWidth();px++)padded.setPixel(px,py,previous.getPixel(Math.clamp(px-gutter,0,previous.getWidth()-1),Math.clamp(py-gutter,0,previous.getHeight()-1)));
                    RenderSystem.getDevice().createCommandEncoder().writeToTexture(target.texture,padded,level,0,(x>>level)-gutter,(y>>level)-gutter);
                if(level+1<levels){if(mips[level+1]==null)mips[level+1]=new NativeImage(Math.max(1,previous.getWidth()/2),Math.max(1,previous.getHeight()/2),false);PbrMipmaps.downsample(previous,mips[level+1],labSpecular);previous=mips[level+1];}
            }}finally{if(!cached){for(var image:mips)if(image!=null)image.close();for(var image:pads)if(image!=null)image.close();}}
            drawn.put(target,frame);
        }
        public void close(){for(var chain:mipScratch.values())for(var image:chain)if(image!=null)image.close();for(var chain:paddingScratch.values())for(var image:chain)if(image!=null)image.close();animationScratchBytes-=scratchBytes;scratchBytes=0;mipScratch.clear();paddingScratch.clear();drawn.clear();if(normal!=null)normal.close();if(specular!=null)specular.close();if(normalFrame!=null)normalFrame.close();if(specularFrame!=null)specularFrame.close();}
    }
}
