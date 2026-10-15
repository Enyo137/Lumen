package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;

/** Implemented by Vulkan render passes: the Lumen pipeline behind the bound native pipeline, if any. */
public interface LogicalPipelineAccess {
    void lumen$logical(RenderPipeline pipeline);
}
