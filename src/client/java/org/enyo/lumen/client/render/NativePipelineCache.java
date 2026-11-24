package org.enyo.lumen.client.render;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import java.util.List;
import net.minecraft.resources.Identifier;
/** Retires only Lumen pipelines through the game's deferred GPU destruction queue. */
public interface NativePipelineCache {
    long lumen$generation();
    long lumen$driverCache();
    boolean lumen$releasePipeline(com.mojang.blaze3d.vulkan.VulkanRenderPipeline pipeline);
    long lumen$pipelineReuseHits();
    void lumen$saveDriverCache();
    default long lumen$shaderBinaryHits(){return 0;}
    default long lumen$shaderBinaryMisses(){return 0;}
    void lumen$retire(RenderPipeline pipeline, List<Identifier> shaders);
}
