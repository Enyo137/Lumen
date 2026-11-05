package org.enyo.lumen.client.render;

import org.enyo.lumen.client.pack.NativeShaderPack;
import java.util.List;

/** Development GPU lifetime/layout regression, invoked only by the Vulkan smoke test. */
public final class SharedResourcesSmokeTest {
    public static void run(){
        var singleDomain=new GpuResourceDomain();
        var singleSpec=new NativeShaderPack.Target("RGBA8_UNORM",1,0,0,false,false,false,List.of(0f,0f,0f,0f));
        try(var single=new NamedTarget("single-shadow-test",singleSpec,32,24,singleDomain,"shadow-target",0,true)){
            if(singleDomain.requestedTextureBytes()!=32L*24*4)throw new AssertionError("Single target allocated redundant images");
            var image=single.current();single.flip();
            if(single.current()!=image||single.next()!=image)throw new AssertionError("Single target changed storage");
            single.beginFrame(com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder());
        }
        var domain=new GpuResourceDomain();
        var spec=new NativeShaderPack.Target("RGBA8_UNORM",1,0,0,true,true,false,List.of(0f,0f,0f,0f));
        var first=new NamedTarget("shared-test",spec,32,24,domain);
        try(var second=new NamedTarget("shared-test",spec,32,24,domain);
            var resized=new NamedTarget("shared-test",spec,64,24,domain);
            var separate=new NamedTarget("shared-test",spec,32,24)){
            if(first.current().texture!=second.current().texture||first.history().texture!=second.history().texture)throw new AssertionError("Compatible targets not shared");
            if(first.current().texture==resized.current().texture||first.current().texture==separate.current().texture)throw new AssertionError("Incompatible owners alias");
            first.flip();if(first.current().texture==second.current().texture)throw new AssertionError("Ping-pong state must remain independent");
            first.close();second.reset(com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder());
            if(second.current().texture.isClosed())throw new AssertionError("Closing one owner destroyed live texture");
        }finally{first.close();}
        org.enyo.lumen.client.LumenClient.LOGGER.info("LUMEN_SHARED_RESOURCES: PASS (compatible targets/history share; resize and independent domains isolate; partial owner retirement survives)");
    }
}
