package com.mojang.blaze3d.vulkan.glsl;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.vulkan.*;
import java.util.*;
import org.enyo.lumen.client.render.LegacyGraphicsStages;
import org.enyo.lumen.client.pack.LegacyShaderCompiler;
import org.lwjgl.system.*;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.vulkan.*;
import static org.lwjgl.vulkan.VK12.*;

/** Links all authored graphics stages against one native descriptor layout. */
public final class LumenGraphicsCompiler {
    public record Extra(LegacyShaderCompiler.Stage stage,long module) { }
    private static final Map<RenderPipeline,List<Extra>> PENDING=new IdentityHashMap<>();
    private LumenGraphicsCompiler() { }
    public static List<Extra> pending(RenderPipeline pipeline){return PENDING.getOrDefault(pipeline,List.of());}
    public static void release(VulkanDevice device,RenderPipeline pipeline){
        var modules=PENDING.remove(pipeline);if(modules!=null)modules.forEach(module->vkDestroyShaderModule(device.vkDevice(),module.module(),null));
    }
    public static IntermediaryShaderModule parse(String name,String source,LegacyShaderCompiler.Stage stage)throws ShaderCompileException{
        long compiler=Shaderc.shaderc_compiler_initialize(),options=Shaderc.shaderc_compile_options_initialize(),result=0;
        var text=MemoryUtil.memUTF8(source,false);var file=MemoryUtil.memUTF8(name);var entry=MemoryUtil.memUTF8("main");
        try{
            Shaderc.shaderc_compile_options_set_target_env(options,Shaderc.shaderc_target_env_vulkan,Shaderc.shaderc_env_version_vulkan_1_2);
            Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options,true);
            Shaderc.shaderc_compile_options_set_auto_map_locations(options,true);
            Shaderc.shaderc_compile_options_set_generate_debug_info(options);
            result=Shaderc.shaderc_compile_into_spv(compiler,text,stage.shadercKind,file,entry,options);
            if(Shaderc.shaderc_result_get_compilation_status(result)!=Shaderc.shaderc_compilation_status_success)throw new ShaderCompileException(name+": "+Shaderc.shaderc_result_get_error_message(result));
            var bytes=Shaderc.shaderc_result_get_bytes(result);var copy=MemoryUtil.memAlloc(bytes.remaining());MemoryUtil.memCopy(bytes,copy);
            IntermediaryShaderModule module;
            try{module=IntermediaryShaderModule.createFromSpirv(name,copy);}catch(Throwable error){MemoryUtil.memFree(copy);throw error;}
            if(source.contains("#define LUMEN_STORAGE 1"))LumenStorageReflection.separate(module);
            return module;
        }finally{
            if(result!=0)Shaderc.shaderc_result_release(result);
            Shaderc.shaderc_compile_options_release(options);Shaderc.shaderc_compiler_release(compiler);
            MemoryUtil.memFree(text);MemoryUtil.memFree(file);MemoryUtil.memFree(entry);
        }
    }
    public static GlslCompiler.CompiledModules compile(VulkanDevice device,RenderPipeline pipeline,IntermediaryShaderModule vertex,IntermediaryShaderModule fragment)throws ShaderCompileException{
        var sources=LegacyGraphicsStages.sources(pipeline);var intermediates=new ArrayList<IntermediaryShaderModule>();var handles=new ArrayList<Extra>();
        long vertexHandle=0,fragmentHandle=0;VulkanBindGroupLayout layout=null;
        try{
            try(var stack=MemoryStack.stackPush()){
                var features=VkPhysicalDeviceFeatures.calloc(stack);vkGetPhysicalDeviceFeatures(device.vkDevice().getPhysicalDevice(),features);
                for(var source:sources){
                    if(source.stage()==LegacyShaderCompiler.Stage.GEOMETRY&&!features.geometryShader())throw new ShaderCompileException("GPU does not support geometry shaders");
                    if(source.stage()!=LegacyShaderCompiler.Stage.GEOMETRY&&!features.tessellationShader())throw new ShaderCompileException("GPU does not support tessellation shaders");
                }
            }
            for(var source:sources)intermediates.add(parse(pipeline.getLocation()+"/"+source.stage().extension,GlslPreprocessor.injectDefines(source.source(),pipeline.getShaderDefines()),source.stage()));
            var chain=new ArrayList<IntermediaryShaderModule>();chain.add(vertex);chain.addAll(intermediates);chain.add(fragment);
            var entries=new ArrayList<VulkanBindGroupLayout.Entry>();for(var module:chain)addBindings(entries,module,pipeline);
            var attributes=new ArrayList<String>();for(var format:pipeline.getVertexFormatBindings())if(format!=null)for(var attribute:format.getElements())attributes.add(attribute.name());
            vertex.rebind(attributes,entries);LumenVertexInputs.byFormatIndex(vertex,attributes);
            for(int i=1;i<chain.size();i++)chain.get(i).rebind(chain.get(i).inputs().stream().map(SpvVariable::name).toList(),entries);
            // Correct matrices, arrays and interface blocks after the native scalar-location rebinder.
            var restoreVertex=LumenStageInterfaces.keepVertexOutputs(vertex);
            try{
                LumenStageInterfaces.link(chain,sources.stream().map(LegacyGraphicsStages.Source::stage).toList());
                vertexHandle=vertex.createVulkanShaderModule(device);
            }finally{restoreVertex.run();}
            fragmentHandle=fragment.createVulkanShaderModule(device);
            for(int i=0;i<intermediates.size();i++)handles.add(new Extra(sources.get(i).stage(),intermediates.get(i).createVulkanShaderModule(device)));
            layout=VulkanBindGroupLayout.create(device,entries,pipeline.getLocation().toString());
            PENDING.put(pipeline,List.copyOf(handles));
            return new GlslCompiler.CompiledModules(vertexHandle,fragmentHandle,layout);
        }catch(Throwable error){
            if(vertexHandle!=0)vkDestroyShaderModule(device.vkDevice(),vertexHandle,null);
            if(fragmentHandle!=0)vkDestroyShaderModule(device.vkDevice(),fragmentHandle,null);
            for(var handle:handles)vkDestroyShaderModule(device.vkDevice(),handle.module(),null);
            if(layout!=null)vkDestroyDescriptorSetLayout(device.vkDevice(),layout.handle(),null);
            throw error;
        }finally{intermediates.forEach(IntermediaryShaderModule::close);}
    }
    private static void addBindings(List<VulkanBindGroupLayout.Entry> entries,IntermediaryShaderModule module,RenderPipeline pipeline)throws ShaderCompileException{
        for(var buffer:module.uniformBuffers()){
            if(BindGroupLayout.flattenUniforms(pipeline.getBindGroupLayouts()).stream().noneMatch(description->description.name().equals(buffer.name())))throw new ShaderCompileException("Missing stage uniform buffer: "+buffer.name());
            add(entries,new VulkanBindGroupLayout.Entry(VulkanBindGroupLayout.VulkanBindGroupEntryType.UNIFORM_BUFFER,buffer.name(),null));
        }
        for(var sampler:module.samplers()){
            var uniform=BindGroupLayout.flattenUniforms(pipeline.getBindGroupLayouts()).stream().filter(description->description.name().equals(sampler.name())).findFirst();
            if(uniform.isPresent()){
                if(sampler.dimensions()!=5)throw new ShaderCompileException("Stage texel buffer has wrong sampler type: "+sampler.name());
                add(entries,new VulkanBindGroupLayout.Entry(VulkanBindGroupLayout.VulkanBindGroupEntryType.TEXEL_BUFFER,sampler.name(),uniform.get().gpuFormat()));
            }else{
                if(BindGroupLayout.flattenSamplers(pipeline.getBindGroupLayouts()).stream().noneMatch(sampler.name()::equals))throw new ShaderCompileException("Missing stage sampler: "+sampler.name());
                add(entries,new VulkanBindGroupLayout.Entry(VulkanBindGroupLayout.VulkanBindGroupEntryType.SAMPLED_IMAGE,sampler.name(),null));
            }
        }
    }
    private static void add(List<VulkanBindGroupLayout.Entry> entries,VulkanBindGroupLayout.Entry entry){if(entries.stream().noneMatch(existing->existing.type()==entry.type()&&existing.name().equals(entry.name())))entries.add(entry);}
}
