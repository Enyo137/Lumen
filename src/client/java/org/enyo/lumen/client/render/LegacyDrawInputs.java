package org.enyo.lumen.client.render;
import java.util.*;
import java.nio.*;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.*;import com.mojang.renderpearl.api.commands.*;import com.mojang.renderpearl.api.device.*;
/** Immutable buffers let material IDs share pipelines without overwriting queued draws. */
final class LegacyDrawInputs implements AutoCloseable {
    static final int DYNAMIC=Integer.MIN_VALUE;
    static final String ID="int(lumenLegacyDraw.material.x)";
    static final String GLSL="layout(std140) uniform LumenDrawMaterial {ivec4 material;} lumenLegacyDraw;\n";
    private final Map<Integer,com.mojang.renderpearl.api.buffers.GpuBufferSlice> buffers=new HashMap<>();
    private final List<GpuBuffer> allocations=new ArrayList<>();
    void prepare(int id){buffer(id);}
    void prepareAll(Collection<Integer> ids){
        var missing=ids.stream().filter(id->!buffers.containsKey(id)).distinct().sorted().toList();
        int alignment=Math.max(1,RenderSystem.getDevice().getDeviceInfo().limits().minUniformOffsetAlignment());
        int stride=(16+alignment-1)/alignment*alignment;
        // Sealed pages are never appended to or overwritten while queued draws can reference them.
        for(int first=0;first<missing.size();first+=256){
            int count=Math.min(256,missing.size()-first);
            var data=ByteBuffer.allocateDirect(count*stride).order(ByteOrder.nativeOrder());
            for(int i=0;i<count;i++)data.putInt(i*stride,missing.get(first+i));
            var page=RenderSystem.getDevice().createBuffer(()->"Lumen immutable draw materials",GpuBuffer.USAGE_UNIFORM,data);
            allocations.add(page);
            for(int i=0;i<count;i++)buffers.put(missing.get(first+i),page.slice((long)i*stride,16));
        }
    }
    private com.mojang.renderpearl.api.buffers.GpuBufferSlice buffer(int id){
        return buffers.computeIfAbsent(id,value->{
            var data=ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).putInt(value).putInt(0).putInt(0).putInt(0);data.flip();
            var buffer=RenderSystem.getDevice().createBuffer(()->"Lumen draw material "+value,GpuBuffer.USAGE_UNIFORM,data);
            allocations.add(buffer);return buffer.slice();
        });
    }
    void bind(RenderPass pass,int id){pass.setUniform("LumenDrawMaterial",buffer(id));}
    public void close(){allocations.forEach(GpuBuffer::close);allocations.clear();buffers.clear();}
}
