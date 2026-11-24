package org.enyo.lumen.mixin.client;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vulkan.VulkanDevice;
import com.mojang.blaze3d.vulkan.VulkanRenderPipeline;
import com.mojang.blaze3d.vulkan.glsl.IntermediaryShaderModule;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.Identifier;
import org.enyo.lumen.client.render.NativePipelineCache;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(VulkanDevice.class)
public abstract class VulkanDeviceMixin implements NativePipelineCache {
    @org.spongepowered.asm.mixin.Unique private org.enyo.lumen.client.render.ShaderBinaryCache lumen$shaderBinaries;
    @Override public long lumen$shaderBinaryHits(){return lumen$shaderBinaries==null?0:lumen$shaderBinaries.hits();}
    @Override public long lumen$shaderBinaryMisses(){return lumen$shaderBinaries==null?0:lumen$shaderBinaries.misses();}
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method="compileShader",at=@org.spongepowered.asm.mixin.injection.At(value="INVOKE",target="Lcom/mojang/blaze3d/vulkan/glsl/GlslCompiler;createIntermediary(Ljava/lang/String;Ljava/lang/String;Lcom/mojang/blaze3d/shaders/ShaderType;)Lcom/mojang/blaze3d/vulkan/glsl/IntermediaryShaderModule;"))
    private IntermediaryShaderModule lumen$cachedShader(com.mojang.blaze3d.vulkan.glsl.GlslCompiler compiler,String name,String source,com.mojang.blaze3d.shaders.ShaderType type,com.llamalad7.mixinextras.injector.wrapoperation.Operation<IntermediaryShaderModule> original)throws com.mojang.blaze3d.vulkan.glsl.ShaderCompileException{
        if(!name.startsWith("lumen_"))return original.call(compiler,name,source,type);
        if(lumen$shaderBinaries==null)lumen$shaderBinaries=org.enyo.lumen.client.render.ShaderBinaryCache.runtime();
        return lumen$shaderBinaries.compile(compiler,name,source,type);
    }
    @org.spongepowered.asm.mixin.Unique private final org.enyo.lumen.client.render.EquivalentPipelines lumen$equivalent=new org.enyo.lumen.client.render.EquivalentPipelines();
    @Override public boolean lumen$releasePipeline(VulkanRenderPipeline pipeline){return lumen$equivalent.release(pipeline);}
    @Override public long lumen$pipelineReuseHits(){return lumen$equivalent.hits();}
    @com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod(method="compilePipeline")
    private VulkanRenderPipeline lumen$equivalentPipeline(RenderPipeline pipeline,com.mojang.blaze3d.shaders.ShaderSource source,com.llamalad7.mixinextras.injector.wrapoperation.Operation<VulkanRenderPipeline> original){
        if(!pipeline.getVertexShader().getNamespace().equals("lumen"))return original.call(pipeline,source);
        // Source providers can perform the legacy bridge. Fingerprinting and a
        // cache miss must consume the same result without translating twice.
        var memo=new java.util.HashMap<java.util.List<Object>,String>();
        com.mojang.blaze3d.shaders.ShaderSource cached=(id,type)->memo.computeIfAbsent(java.util.List.of(id,type),key->source.get(id,type));
        return lumen$equivalent.acquire(org.enyo.lumen.client.render.EquivalentPipelines.key(pipeline,cached),()->original.call(pipeline,cached));
    }
    @org.spongepowered.asm.mixin.Unique private org.enyo.lumen.client.render.DriverPipelineCache lumen$driver;
    @Override public long lumen$driverCache(){if(lumen$driver==null)lumen$driver=new org.enyo.lumen.client.render.DriverPipelineCache((VulkanDevice)(Object)this);return lumen$driver.handle();}
    @Override public void lumen$saveDriverCache(){if(lumen$driver!=null)lumen$driver.save();}
    @org.spongepowered.asm.mixin.injection.Inject(method="close",at=@org.spongepowered.asm.mixin.injection.At(value="INVOKE",target="Lorg/lwjgl/vulkan/VK12;vkDestroyDevice(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkAllocationCallbacks;)V"))
    private void lumen$closeDriver(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){org.enyo.lumen.client.render.TerrainOcclusion.close();if(lumen$driver!=null){lumen$driver.close();lumen$driver=null;}}
    @org.spongepowered.asm.mixin.injection.Inject(method="close",at=@org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void lumen$retireTerrainQueryPipeline(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){org.enyo.lumen.client.render.TerrainOcclusion.retirePipeline();}
    @org.spongepowered.asm.mixin.Unique private long lumen$generation;
    @Override public long lumen$generation(){return lumen$generation;}
    @org.spongepowered.asm.mixin.injection.Inject(method="clearPipelineCache",at=@org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void lumen$invalidate(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){lumen$generation++;}
    @Shadow @Final private Map<RenderPipeline, VulkanRenderPipeline> pipelineCache;
    @Shadow @Final private Map<Object, IntermediaryShaderModule> shaderCache;

    @Override public void lumen$retire(RenderPipeline pipeline, List<Identifier> shaders) {
        org.enyo.lumen.client.render.LegacyGraphicsStages.unregister(pipeline);
        var compiled = pipelineCache.remove(pipeline);
        if (compiled != null) ((VulkanDevice)(Object)this).createCommandEncoder().queueForDestroy(compiled);
        var entries = shaderCache.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            String key = entry.getKey().toString();
            if (shaders.stream().anyMatch(shader -> key.startsWith(shader + " ("))) {
                entry.getValue().close();
                entries.remove();
            }
        }
    }
}
