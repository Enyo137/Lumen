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
    private final Map<Integer,GpuBuffer> buffers=new HashMap<>();
    void prepare(int id){buffer(id);}
    private GpuBuffer buffer(int id){
        return buffers.computeIfAbsent(id,value->{
            var data=ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder()).putInt(value).putInt(0).putInt(0).putInt(0);data.flip();
            return RenderSystem.getDevice().createBuffer(()->"Lumen draw material "+value,GpuBuffer.USAGE_UNIFORM,data);
        });
    }
    void bind(RenderPass pass,int id){pass.setUniform("LumenDrawMaterial",buffer(id));}
    public void close(){buffers.values().forEach(GpuBuffer::close);buffers.clear();}
}
