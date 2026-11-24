package org.enyo.lumen.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.*;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import java.util.*;
import java.util.function.Supplier;

/** Native objects may be shared; logical pipelines and their resource owners stay distinct. */
public final class EquivalentPipelines {
    private final Map<Object,VulkanRenderPipeline> compiled=new HashMap<>();
    private final Map<VulkanRenderPipeline,Ownership> owners=new IdentityHashMap<>();
    private static final class Ownership {final Object key;int references=1;Ownership(Object key){this.key=key;}}
    private long hits;
    public long hits(){return hits;}
    public static Object key(RenderPipeline pipeline,ShaderSource source){
        if(!pipeline.getVertexShader().getNamespace().equals("lumen")||!pipeline.getFragmentShader().getNamespace().equals("lumen"))return null;
        String vertex=source.get(pipeline.getVertexShader(),ShaderType.VERTEX),fragment=source.get(pipeline.getFragmentShader(),ShaderType.FRAGMENT);
        if(vertex==null||fragment==null)return null;
        var key=new ArrayList<Object>();
        key.add(vertex);key.add(fragment);key.add(pipeline.getShaderDefines());
        key.add(pipeline.getDepthStencilState());key.add(pipeline.getPolygonMode());key.add(pipeline.isCull());key.add(pipeline.getPrimitiveTopology());
        key.add(Arrays.asList(pipeline.getColorTargetStates().clone()));key.add(Arrays.asList(pipeline.getVertexFormatBindings().clone()));
        var graph=ComputeGraph.graphics(pipeline);
        // Storage layouts have two image bindings per slot and one uniform binding.
        // Handles and image contents differ, but their Vulkan layout definitions match.
        key.add(graph==null?-1:graph.descriptorImageCount());
        key.add(LegacyMeshAttributes.needed(pipeline));key.add(LegacyMeshAttributes.sodium(pipeline));
        for(var layout:pipeline.getBindGroupLayouts())key.add(List.of(List.copyOf(layout.getSamplers()),List.copyOf(layout.getUniforms())));
        key.add(LegacyGraphicsStages.registered(pipeline)?LegacyGraphicsStages.sources(pipeline):List.of());
        return Collections.unmodifiableList(key);
    }
    public VulkanRenderPipeline acquire(Object key,Supplier<VulkanRenderPipeline> compile){
        if(key==null)return compile.get();
        var existing=compiled.get(key);
        if(existing!=null){owners.get(existing).references++;hits++;return existing;}
        var result=compile.get();
        if(result.isValid()){compiled.put(key,result);owners.put(result,new Ownership(key));}
        return result;
    }
    /** True lets native destruction proceed; each logical cache entry releases once. */
    public boolean release(VulkanRenderPipeline pipeline){
        var owner=owners.get(pipeline);
        if(owner==null)return true;
        if(--owner.references>0)return false;
        owners.remove(pipeline);compiled.remove(owner.key,pipeline);return true;
    }
}
