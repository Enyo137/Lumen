package org.enyo.lumen.client.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;

/** Native objects may be shared; logical pipelines and their resource owners stay distinct. */
public final class EquivalentPipelines {
    private EquivalentPipelines(){}
    /**
     * Everything that reaches the native pipeline: code, defines, fixed-function state, vertex
     * formats, set-0 bindings, and the shape (not the handles) of Lumen's storage and mesh sets.
     */
    public static Object key(RenderPipeline pipeline,LumenPipelineBuilder.Sources sources,int storageImages){
        var key=new ArrayList<Object>();
        key.add(sources.vertex());key.add(sources.fragment());key.add(sources.extras());key.add(pipeline.getShaderDefines());
        key.add(pipeline.getDepthStencilState());key.add(pipeline.getPolygonMode());key.add(pipeline.isCull());key.add(pipeline.getPrimitiveTopology());
        key.add(List.copyOf(new ArrayList<>(pipeline.getColorTargetStates())));key.add(new ArrayList<>(pipeline.getVertexFormatBindings()));
        // Storage layouts have two image bindings per slot and one uniform binding; identically defined layouts are compatible.
        key.add(storageImages);
        key.add(LegacyMeshAttributes.needed(pipeline));key.add(LegacyMeshAttributes.sodium(pipeline));
        key.add(pipeline.pushConstantSize());key.add(pipeline.wantsDepthTexture());
        for(var layout:pipeline.getBindGroupLayouts())key.add(layout.uniforms());
        return Collections.unmodifiableList(key);
    }
}
