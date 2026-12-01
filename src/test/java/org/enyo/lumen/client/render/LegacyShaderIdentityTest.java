package org.enyo.lumen.client.render;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LegacyShaderIdentityTest {
    private RenderPipeline pipeline(boolean cull,boolean define,boolean otherLayout){
        var builder=RenderPipeline.builder().withLocation("lumen/identity_test").withVertexShader("core/entity").withFragmentShader("core/entity")
            .withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.TRIANGLES).withCull(cull).withVertexBinding(0,otherLayout?DefaultVertexFormat.BLOCK:DefaultVertexFormat.ENTITY)
            .withColorTargetState(0,new ColorTargetState(Optional.empty(),GpuFormat.RGBA8_UNORM,ColorTargetState.WRITE_ALL));
        if(define)builder.withShaderDefine("NO_OVERLAY");return builder.build();
    }
    @Test void drawStateChangesReuseShaderModules(){
        assertEquals(LegacyShaderIdentity.key("pack","entity",pipeline(true,false,false),-1),LegacyShaderIdentity.key("pack","entity",pipeline(false,false,false),-1));
    }
    @Test void blendFunctionChangesRequireDifferentModules(){
        var opaque=pipeline(true,false,false);
        var translucent=RenderPipeline.builder().withLocation("lumen/identity_test").withVertexShader("core/entity").withFragmentShader("core/entity")
            .withPrimitiveTopology(com.mojang.blaze3d.PrimitiveTopology.TRIANGLES).withCull(true).withVertexBinding(0,DefaultVertexFormat.ENTITY)
            .withColorTargetState(0,new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT),GpuFormat.RGBA8_UNORM,ColorTargetState.WRITE_ALL)).build();
        assertNotEquals(LegacyShaderIdentity.key("pack","entity",opaque,-1),LegacyShaderIdentity.key("pack","entity",translucent,-1));
    }
    @Test void codeAndVertexLayoutChangesRequireDifferentModules(){
        String key=LegacyShaderIdentity.key("pack","entity",pipeline(true,false,false),-1);
        assertNotEquals(key,LegacyShaderIdentity.key("pack","entity",pipeline(true,true,false),-1));
        assertNotEquals(key,LegacyShaderIdentity.key("pack","entity",pipeline(true,false,true),-1));
        assertNotEquals(key,LegacyShaderIdentity.key("other-pack","entity",pipeline(true,false,false),-1));
    }
    @Test void originalRolesAndMaterialAliasesRemainSeparate(){
        var pipeline=pipeline(true,false,false);String key=LegacyShaderIdentity.key("pack","entity",pipeline,LegacyDrawInputs.DYNAMIC);
        assertNotEquals(key,LegacyShaderIdentity.key("pack","hand",pipeline,LegacyDrawInputs.DYNAMIC));
        assertNotEquals(key,LegacyShaderIdentity.key("pack","entity",pipeline,7));
    }
    @Test void identicalInterfacesCompileOnce(){
        String key=new String("interface-cache-test");var calls=new AtomicInteger();
        var first=LegacyShaderIdentity.inputs(key,()->{calls.incrementAndGet();return Set.of("normal","uv");});
        assertSame(first,LegacyShaderIdentity.inputs(new String(key),()->{calls.incrementAndGet();return Set.of();}));assertEquals(1,calls.get());
    }
    @Test void identicalSourceVariantsAdaptOnceAndStagesStaySeparate(){
        String key=new String("source-cache-test");var calls=new AtomicInteger();
        assertEquals("vertex",LegacyShaderIdentity.source(key,"vertex",()->{calls.incrementAndGet();return "vertex";}));
        assertEquals("vertex",LegacyShaderIdentity.source(new String(key),"vertex",()->{calls.incrementAndGet();return "wrong";}));
        assertEquals("fragment",LegacyShaderIdentity.source(key,"fragment",()->{calls.incrementAndGet();return "fragment";}));
        assertEquals(2,calls.get());
    }
    @Test void resourceChangesReplaceCachedAdaptations(){
        String key=new String("resource-source-cache-test");var calls=new AtomicInteger();
        assertEquals("old",LegacyShaderIdentity.source(key,"vertex","native-old",()->{calls.incrementAndGet();return "old";}));
        assertEquals("old",LegacyShaderIdentity.source(key,"vertex",new String("native-old"),()->{calls.incrementAndGet();return "wrong";}));
        assertEquals("new",LegacyShaderIdentity.source(key,"vertex","native-new",()->{calls.incrementAndGet();return "new";}));
        assertEquals(2,calls.get());
    }
}
