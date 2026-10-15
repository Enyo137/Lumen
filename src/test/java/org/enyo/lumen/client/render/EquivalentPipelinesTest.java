package org.enyo.lumen.client.render;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.blaze3d.pipeline.*;import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.pipeline.*;
import java.util.*;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class EquivalentPipelinesTest {
    private RenderPipeline pipeline(String name,GpuFormat format,boolean cull,String sampler){
        return RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("lumen",name))
            .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.TRIANGLES)
            .withVertexShader(Identifier.fromNamespaceAndPath("lumen",name+"/vertex"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("lumen",name+"/fragment"))
            .withCull(cull).withBindGroupLayout(BindGroupLayout.builder().withUniform(sampler,UniformType.COMBINED_IMAGE_SAMPLER).build())
            .withColorTargetState(0,new ColorTargetState(Optional.empty(),format,ColorTargetState.WRITE_ALL)).build();
    }
    @Test void comparesCodeAndLayoutsRatherThanGeneratedNames(){
        var source=new LumenPipelineBuilder.Sources("vertex","fragment",List.of());
        Object key=EquivalentPipelines.key(pipeline("first",GpuFormat.RGBA8_UNORM,false,"Source"),source,-1);
        assertEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,false,"Source"),source,-1));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA16_FLOAT,false,"Source"),source,-1));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,true,"Source"),source,-1));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,false,"Other"),source,-1));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,false,"Source"),new LumenPipelineBuilder.Sources("changed","changed",List.of()),-1));
    }
}
