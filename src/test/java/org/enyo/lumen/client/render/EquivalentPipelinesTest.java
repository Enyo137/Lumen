package org.enyo.lumen.client.render;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.shaders.*;
import java.util.*;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class EquivalentPipelinesTest {
    private RenderPipeline pipeline(String name,GpuFormat format,boolean cull,String sampler){
        return RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("lumen",name))
            .withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.TRIANGLES)
            .withVertexShader(Identifier.fromNamespaceAndPath("lumen",name+"/vertex"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("lumen",name+"/fragment"))
            .withCull(cull).withBindGroupLayout(BindGroupLayout.builder().withSampler(sampler).build())
            .withColorTargetState(0,new ColorTargetState(Optional.empty(),format,ColorTargetState.WRITE_ALL)).build();
    }
    @Test void comparesCodeAndLayoutsRatherThanGeneratedNames(){
        ShaderSource source=(id,type)->type==ShaderType.VERTEX?"vertex":"fragment";
        Object key=EquivalentPipelines.key(pipeline("first",GpuFormat.RGBA8_UNORM,false,"Source"),source);
        assertEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,false,"Source"),source));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA16_FLOAT,false,"Source"),source));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,true,"Source"),source));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,false,"Other"),source));
        assertNotEquals(key,EquivalentPipelines.key(pipeline("second",GpuFormat.RGBA8_UNORM,false,"Source"),(id,type)->"changed"));
    }
}
