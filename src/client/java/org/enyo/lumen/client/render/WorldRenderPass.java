package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.enyo.lumen.client.LumenShaderManager;
import org.joml.Vector4fc;
import org.lwjgl.PointerBuffer;

/**
 * Minecraft 26.3 draws terrain, entities, block entities and translucent geometry into one shared
 * world pass. Lumen's programs write different G-buffer attachments per category, so this proxy stands
 * in for Minecraft's world passes: each bound pipeline is classified, and when the category changes the
 * proxy closes its inner pass and opens the category's Lumen pass (loading, not clearing, the targets),
 * replaying bound uniforms, buffers and scissor. Iris's Vulkan backend switches attachments the same way.
 * Between inner passes nothing is open, so Lumen can run its mid-frame passes ({@link #suspend}).
 */
public final class WorldRenderPass implements RenderPass {
    private static final ThreadLocal<Boolean> CREATING=ThreadLocal.withInitial(()->false);
    private static WorldRenderPass active;

    /** True while Lumen opens its own inner passes; they must not be wrapped again. */
    public static boolean creating(){return CREATING.get();}
    /** Closes the active world pass's inner pass so copies and Lumen passes can run; drawing reopens it. */
    public static void suspend(){if(active!=null)active.closeInner();}

    /** Wraps a vanilla world pass that targets the main color buffer while a Lumen frame is prepared. */
    public static RenderPass wrap(CommandEncoder encoder,RenderPassDescriptor descriptor){
        if(creating()||GeometryHooks.guiRendering()||ShadowRenderer.drawing!=null)return null;
        var manager=LumenShaderManager.INSTANCE;var renderer=manager==null?null:manager.activeRenderer();
        if(renderer==null||!renderer.worldFrameActive())return null;
        if(descriptor.colorAttachments().size()!=1)return null;
        var color=descriptor.colorAttachments().getFirst();
        var main=net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
        if(color==null||color.textureView().texture()!=main.getColorTexture())return null;
        return new WorldRenderPass(encoder,descriptor,renderer);
    }

    private sealed interface Kind permits Vanilla,Terrain,Geometry,Special {}
    private record Vanilla() implements Kind {}
    private record Terrain(int mode,int layer,boolean translucent) implements Kind {}
    private record Geometry(GeometryStage stage) implements Kind {}
    private record Special(GeometryStage stage) implements Kind {}

    private final CommandEncoder encoder;
    private final RenderPassDescriptor descriptor;
    private final VulkanPackRenderer renderer;
    private RenderPass inner;
    private Kind kind;
    private boolean cleared;
    private final Map<String,Object> uniforms=new LinkedHashMap<>();
    private record Texture(GpuTextureView view,GpuSampler sampler){}
    private final GpuBufferSlice[] vertexBuffers=new GpuBufferSlice[RenderPass.MAX_VERTEX_BUFFERS];
    private GpuBuffer indexBuffer;private IndexType indexType;
    private int[] scissor;
    private final ArrayDeque<Supplier<String>> debugGroups=new ArrayDeque<>();
    private CompiledRenderPipeline pipeline;

    private WorldRenderPass(CommandEncoder encoder,RenderPassDescriptor descriptor,VulkanPackRenderer renderer){
        this.encoder=encoder;this.descriptor=descriptor;this.renderer=renderer;active=this;
    }

    private Kind classify(CompiledRenderPipeline compiled){
        var logical=NativePipelines.logical(compiled);
        if(logical!=null){
            var stage=renderer.geometryStageOf(logical);
            return stage==null?new Vanilla():new Geometry(stage);
        }
        RenderPipeline source=NativePipelines.source(compiled);
        if(source==null)return new Vanilla();
        if(isTerrain(source)&&renderer.terrainReplaces(source))return new Terrain(TranslucentHooks.surface()?2:TranslucentHooks.active()?1:0,TranslucentHooks.layer(),TranslucentHooks.translucentGroup());
        var special=renderer.specialStage(source);
        return special==null?new Vanilla():new Special(special);
    }
    static boolean isTerrain(RenderPipeline pipeline){
        return "core/terrain".equals(PipelineShaders.vertexPath(pipeline))||pipeline.getLocation().getNamespace().equals("sodium")&&pipeline.getLocation().getPath().contains("terrain");
    }

    private void open(Kind next){
        closeInner();
        var color=descriptor.colorAttachments().getFirst();var depth=descriptor.depthAttachment();
        Optional<Vector4fc> clearColor=cleared?Optional.empty():color.clearValue();
        OptionalDouble clearDepth=cleared||depth==null?OptionalDouble.empty():depth.clearValue();
        GpuTextureView depthView=depth==null?null:depth.textureView();
        CREATING.set(true);
        try{
            RenderPass created=switch(next){
                case Terrain ignored->renderer.terrainPass(encoder,descriptor.label(),color.textureView(),clearColor,depthView,clearDepth);
                case Geometry geometry->renderer.stagePass(geometry.stage(),encoder,descriptor.label(),color.textureView(),clearColor,depthView,clearDepth);
                case Special special->renderer.specialPass(special.stage(),encoder,descriptor.label(),color.textureView(),clearColor,depthView,clearDepth);
                case Vanilla ignored->null;
            };
            if(created==null){
                var vanilla=RenderPassDescriptor.builder(descriptor.label()).withColorAttachment(color.textureView(),clearColor).withRenderArea(descriptor.renderArea());
                if(depth!=null)vanilla.withDepthAttachment(depthView,clearDepth);
                created=encoder.createRenderPass(vanilla.build());
                next=new Vanilla();
            }
            inner=created;kind=next;cleared=true;
        }finally{CREATING.set(false);}
        for(var label:debugGroups)inner.pushDebugGroup(label);
        uniforms.forEach((name,value)->{
            if(value instanceof Texture texture)inner.setUniform(name,texture.view(),texture.sampler());
            else inner.setUniform(name,(GpuBufferSlice)value);
        });
        for(int slot=0;slot<vertexBuffers.length;slot++)if(vertexBuffers[slot]!=null)inner.setVertexBuffer(slot,vertexBuffers[slot]);
        if(indexBuffer!=null)inner.setIndexBuffer(indexBuffer,indexType);
        if(scissor!=null)inner.enableScissor(scissor[0],scissor[1],scissor[2],scissor[3]);
    }
    private void closeInner(){
        if(inner==null)return;
        for(int i=0;i<debugGroups.size();i++)inner.popDebugGroup();
        inner.close();inner=null;kind=null;
    }
    private RenderPass drawing(){
        if(inner==null){
            if(pipeline==null)throw new IllegalStateException("Can't draw without a render pipeline");
            setPipeline(pipeline);
        }
        return inner;
    }

    @Override public void setPipeline(CompiledRenderPipeline compiled){
        pipeline=compiled;
        var next=classify(compiled);
        if(inner==null||!Objects.equals(next,kind))open(next);
        inner.setPipeline(compiled);
    }
    @Override public void pushDebugGroup(Supplier<String> label){debugGroups.push(label);if(inner!=null)inner.pushDebugGroup(label);}
    @Override public void popDebugGroup(){debugGroups.pop();if(inner!=null)inner.popDebugGroup();}
    @Override public void writeTimestamp(GpuQueryPool pool,int index){drawing().writeTimestamp(pool,index);}
    @Override public void setUniform(String name,GpuTextureView view,GpuSampler sampler){
        if(view==null)uniforms.remove(name);else uniforms.put(name,new Texture(view,sampler));
        if(inner!=null)inner.setUniform(name,view,sampler);
    }
    @Override public void setUniform(String name,GpuBuffer value){setUniform(name,value.slice());}
    @Override public void setUniform(String name,GpuBufferSlice value){uniforms.put(name,value);if(inner!=null)inner.setUniform(name,value);}
    @Override public void pushConstants(ByteBuffer value){drawing().pushConstants(value);}
    @Override public void enableScissor(int x,int y,int width,int height){scissor=new int[]{x,y,width,height};if(inner!=null)inner.enableScissor(x,y,width,height);}
    @Override public void disableScissor(){scissor=null;if(inner!=null)inner.disableScissor();}
    @Override public void setVertexBuffer(int slot,GpuBufferSlice buffer){vertexBuffers[slot]=buffer;if(inner!=null)inner.setVertexBuffer(slot,buffer);}
    @Override public void setIndexBuffer(GpuBuffer buffer,IndexType type){indexBuffer=buffer;indexType=type;if(inner!=null)inner.setIndexBuffer(buffer,type);}
    @Override public void drawIndexed(int indexCount,int instanceCount,int firstIndex,int vertexOffset,int firstInstance){drawing().drawIndexed(indexCount,instanceCount,firstIndex,vertexOffset,firstInstance);}
    @Override public void multiDrawIndexed(IntBuffer parameters,int instanceCount,int firstInstance,int drawCount){drawing().multiDrawIndexed(parameters,instanceCount,firstInstance,drawCount);}
    @Override public void multiDrawIndexed(PointerBuffer offsets,IntBuffer counts,IntBuffer vertexOffsets,int drawCount){drawing().multiDrawIndexed(offsets,counts,vertexOffsets,drawCount);}
    @Override public void drawIndexedIndirect(GpuBufferSlice commands,int drawCount){drawing().drawIndexedIndirect(commands,drawCount);}
    @Override public <T> void drawMultipleIndexed(Collection<RenderPass.Draw<T>> draws,GpuBuffer defaultIndexBuffer,IndexType defaultIndexType,Collection<String> dynamicUniforms,T argument){
        drawing().drawMultipleIndexed(draws,defaultIndexBuffer,defaultIndexType,dynamicUniforms,argument);
    }
    @Override public void draw(int vertexCount,int instanceCount,int firstVertex,int firstInstance){drawing().draw(vertexCount,instanceCount,firstVertex,firstInstance);}
    @Override public void multiDraw(IntBuffer parameters,int instanceCount,int firstInstance,int drawCount){drawing().multiDraw(parameters,instanceCount,firstInstance,drawCount);}
    @Override public void multiDraw(IntBuffer firstVertices,IntBuffer vertexCounts,int drawCount){drawing().multiDraw(firstVertices,vertexCounts,drawCount);}
    @Override public void drawIndirect(GpuBufferSlice commands,int drawCount){drawing().drawIndirect(commands,drawCount);}
    @Override public void close(){
        // A pass that only clears still has to clear.
        if(!cleared&&inner==null)open(new Vanilla());
        closeInner();
        if(active==this)active=null;
        RenderSystem.assertOnRenderThread();
    }
    /** The inner pass currently receiving draws, for hooks keyed by real passes. */
    public RenderPass inner(){return inner;}
}
