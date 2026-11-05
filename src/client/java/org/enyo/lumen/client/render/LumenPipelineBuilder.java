package org.enyo.lumen.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.backend.vulkan.VulkanConst;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import com.mojang.renderpearl.frontend.shaders.SPIRVModule;
import com.mojang.renderpearl.util.ShaderCompileException;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Object2IntMaps;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;
import org.enyo.lumen.mixin.client.GpuDeviceAccessor;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;
import static org.lwjgl.vulkan.VK12.*;

/**
 * Builds Lumen's graphics pipelines directly, as Iris does on 26.3. Minecraft's pipeline builder
 * matches stage interfaces by location, has no geometry/tessellation stages and binds only its own
 * descriptor set; pack programs need name-linked varyings (including interface blocks), extra stages,
 * Lumen's storage/mesh descriptor sets and its driver pipeline cache. The result is an ordinary
 * {@link FrontendRenderPipeline}, so render passes, uniforms and push descriptors work unchanged.
 * Safe to run on the compile pool: everything here is thread-safe Vulkan object creation.
 */
public final class LumenPipelineBuilder {
    private LumenPipelineBuilder(){}
    public record Sources(String vertex,String fragment,List<LegacyGraphicsStages.Source> extras){
        public Sources{extras=List.copyOf(extras);}
    }
    /** Pipeline properties owned by Lumen registries, captured on the render thread before compiling. */
    public record Layout(long storageSet,long meshSet,boolean mesh,boolean sodiumMesh){
        static Layout of(RenderPipeline pipeline){
            var graph=ComputeGraph.graphics(pipeline);boolean mesh=graph!=null&&LegacyMeshAttributes.needed(pipeline);
            return new Layout(graph==null?0:graph.layout(),mesh?graph.meshLayout():0,mesh,mesh&&LegacyMeshAttributes.sodium(pipeline));
        }
    }

    public static VulkanDevice vulkan(){
        if(((GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend() instanceof VulkanDevice device)return device;
        throw new IllegalStateException("Lumen pipelines require Minecraft's Vulkan backend");
    }

    public static FrontendRenderPipeline build(RenderPipeline pipeline,Sources sources,Layout layout)throws ShaderCompileException{
        var device=vulkan();var cache=ShaderBinaryCache.runtime();var defines=pipeline.getShaderDefines();
        String name=pipeline.getLocation().toString();
        var stages=new ArrayList<Stage>();var texts=new ArrayList<String>();
        stages.add(Stage.VERTEX);texts.add(sources.vertex());
        for(var extra:sources.extras()){stages.add(extra.stage());texts.add(extra.source());}
        stages.add(Stage.FRAGMENT);texts.add(sources.fragment());
        if(stages.contains(Stage.GEOMETRY)||stages.contains(Stage.TESS_CONTROL)||stages.contains(Stage.TESS_EVALUATION))requireStageFeatures(device,stages);
        var modules=new ArrayList<SPIRVModule>();
        try{
            for(int i=0;i<stages.size();i++){
                var id=pipeline.getShaders().get(i==0?ShaderType.VERTEX:ShaderType.FRAGMENT);
                String stageName=(id==null?name:id.toString())+"/"+stages.get(i).extension;
                var spirv=cache.compile(stageName,texts.get(i),stages.get(i),defines);
                modules.add(new SPIRVModule(spirv,i==stages.size()-1?ShaderType.FRAGMENT:ShaderType.VERTEX));
            }
            // Match varyings by name across every stage pair; vertex inputs and fragment outputs keep their locations.
            LumenStageInterfaces.link(modules.stream().map(SPIRVModule::spv).toList(),stages.subList(1,stages.size()-1));
            var declared=new HashMap<String,BindGroupLayout.UniformDescription>();
            for(var uniform:BindGroupLayout.flattenUniforms(pipeline.getBindGroupLayouts()))declared.put(uniform.name(),uniform);
            var indices=new Object2IntOpenHashMap<String>();indices.defaultReturnValue(-1);
            var uniforms=new ArrayList<BindGroupLayout.UniformDescription>();
            for(var module:modules)for(var descriptor:module.reflect().descriptors()){
                // Explicit sets 1 and 2 are Lumen's storage and mesh descriptors, bound by the pass hook.
                if(descriptor.descriptorSetIndex()!=0)continue;
                var uniform=declared.get(descriptor.name());
                if(uniform==null)throw new ShaderCompileException("Unable to find shader defined uniform ("+descriptor.name()+")");
                checkType(uniform,descriptor.resourceType(),descriptor.type().dimensions());
                int binding=indices.getInt(descriptor.name());
                if(binding<0){binding=uniforms.size();indices.put(descriptor.name(),binding);uniforms.add(uniform);}
                descriptor.binding(binding);
            }
            var attributes=attributes(pipeline,modules.getFirst());
            var backend=createPipeline(device,pipeline,name,stages,modules,uniforms,attributes,layout);
            return new FrontendRenderPipeline(name,backend,java.util.Collections.unmodifiableList(new ArrayList<>(pipeline.getVertexFormatBindings())),
                Object2IntMaps.unmodifiable(indices),List.copyOf(uniforms),java.util.Collections.unmodifiableList(new ArrayList<>(pipeline.getColorTargetStates())),
                pipeline.wantsDepthTexture(),pipeline.pushConstantSize()); // Callers push their own range; Lumen fills the mesh words at 64.
        }finally{modules.forEach(SPIRVModule::close);}
    }
    private static void checkType(BindGroupLayout.UniformDescription uniform,int resourceType,int dimensions)throws ShaderCompileException{
        boolean ok=switch(uniform.type()){
            case UNIFORM_BUFFER->resourceType==1;
            case TEXEL_BUFFER->resourceType==7&&dimensions==5;
            // Lumen samples 1D/3D volumes and cube maps through the same combined descriptor.
            case COMBINED_IMAGE_SAMPLER->resourceType==7&&dimensions!=5;
        };
        if(!ok)throw new ShaderCompileException("Uniform type in shader does not match the RenderPipeline for ("+uniform.name()+")");
    }
    private record Attribute(int binding,int location,int offset,int format){}
    private static List<Attribute> attributes(RenderPipeline pipeline,SPIRVModule vertex)throws ShaderCompileException{
        var inputs=new HashMap<String,Integer>();
        for(var input:vertex.reflect().inputs())inputs.put(input.name(),input.location());
        var result=new ArrayList<Attribute>();var formats=pipeline.getVertexFormatBindings();var bound=new java.util.HashSet<Integer>();
        for(int binding=0;binding<formats.size();binding++){
            VertexFormat format=formats.get(binding);if(format==null)continue;
            String previous=null;int previousLocation=0;
            for(var element:format.getElements()){
                Integer location=inputs.get(element.name());if(location==null)continue;
                int resolved=element.name().equals(previous)?previousLocation+1:location;
                result.add(new Attribute(binding,resolved,element.offset(),VulkanConst.toVk(element.format())));bound.add(resolved);
                previous=element.name();previousLocation=resolved;
            }
        }
        for(var input:vertex.reflect().inputs())if(!bound.contains(input.location()))
            throw new ShaderCompileException("vertex shader attrib ("+input.name()+") does not have a matching vertex buffer element in "+pipeline.getLocation());
        return result;
    }
    static int pushConstantSize(RenderPipeline pipeline,Layout layout){return Math.max(pipeline.pushConstantSize(),layout.mesh()?80:0);}
    private static void requireStageFeatures(VulkanDevice device,List<Stage> stages)throws ShaderCompileException{
        try(var stack=MemoryStack.stackPush()){
            var features=VkPhysicalDeviceFeatures.calloc(stack);vkGetPhysicalDeviceFeatures(device.vkDevice().getPhysicalDevice(),features);
            if(stages.contains(Stage.GEOMETRY)&&!features.geometryShader())throw new ShaderCompileException("GPU does not support geometry shaders");
            if((stages.contains(Stage.TESS_CONTROL)||stages.contains(Stage.TESS_EVALUATION))&&!features.tessellationShader())throw new ShaderCompileException("GPU does not support tessellation shaders");
        }
    }
    private static int stageBit(Stage stage){
        return switch(stage){
            case VERTEX->VK_SHADER_STAGE_VERTEX_BIT;case FRAGMENT->VK_SHADER_STAGE_FRAGMENT_BIT;case GEOMETRY->VK_SHADER_STAGE_GEOMETRY_BIT;
            case TESS_CONTROL->VK_SHADER_STAGE_TESSELLATION_CONTROL_BIT;case TESS_EVALUATION->VK_SHADER_STAGE_TESSELLATION_EVALUATION_BIT;
            case COMPUTE->throw new IllegalArgumentException("Compute is not a graphics stage");
        };
    }
    private static void check(int result,String what){if(result!=VK_SUCCESS)throw new IllegalStateException(what+" failed: "+result);}

    private static VulkanRenderPipeline createPipeline(VulkanDevice device,RenderPipeline pipeline,String name,List<Stage> stages,List<SPIRVModule> modules,
            List<BindGroupLayout.UniformDescription> uniforms,List<Attribute> attributes,Layout layout){
        var vk=device.vkDevice();long setLayout=0,pipelineLayout=0,withDepth=0,withoutDepth=0;var shaderModules=new LongArrayList();
        try(var stack=MemoryStack.stackPush()){
            var bindings=VkDescriptorSetLayoutBinding.calloc(uniforms.size(),stack);
            for(int i=0;i<uniforms.size();i++)bindings.get(i).binding(i).descriptorCount(1).stageFlags(VK_SHADER_STAGE_ALL_GRAPHICS).descriptorType(switch(uniforms.get(i).type()){
                case UNIFORM_BUFFER->VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;case COMBINED_IMAGE_SAMPLER->VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;case TEXEL_BUFFER->VK_DESCRIPTOR_TYPE_UNIFORM_TEXEL_BUFFER;});
            var pointer=stack.mallocLong(1);
            // Push descriptors, like Minecraft's own set 0.
            check(vkCreateDescriptorSetLayout(vk,VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(bindings),null,pointer),"Descriptor set layout for "+name);
            setLayout=pointer.get(0);
            var sets=layout.meshSet()!=0?stack.longs(setLayout,layout.storageSet(),layout.meshSet()):layout.storageSet()!=0?stack.longs(setLayout,layout.storageSet()):stack.longs(setLayout);
            var layoutInfo=VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pSetLayouts(sets);
            int pushSize=pushConstantSize(pipeline,layout);
            if(pushSize>0)layoutInfo.pPushConstantRanges(VkPushConstantRange.calloc(1,stack).stageFlags(VK_SHADER_STAGE_ALL).offset(0).size(pushSize));
            check(vkCreatePipelineLayout(vk,layoutInfo,null,pointer),"Pipeline layout for "+name);pipelineLayout=pointer.get(0);

            var stageInfos=VkPipelineShaderStageCreateInfo.calloc(stages.size(),stack);var entry=stack.UTF8("main");
            for(int i=0;i<stages.size();i++){
                check(vkCreateShaderModule(vk,VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(modules.get(i).spv()),null,pointer),"Shader module "+stages.get(i)+" for "+name);
                shaderModules.add(pointer.get(0));
                stageInfos.get(i).sType$Default().stage(stageBit(stages.get(i))).module(pointer.get(0)).pName(entry);
            }
            var formats=pipeline.getVertexFormatBindings();int bufferCount=0;for(var format:formats)if(format!=null)bufferCount++;
            var vertexBuffers=VkVertexInputBindingDescription.calloc(bufferCount,stack);var divisors=VkVertexInputBindingDivisorDescriptionEXT.calloc(bufferCount,stack);int divisorCount=0;
            for(int binding=0,i=0;binding<formats.size();binding++){
                var format=formats.get(binding);if(format==null)continue;
                vertexBuffers.get(i++).binding(binding).stride(format.getVertexSize()).inputRate(format.getStepRate()>0?VK_VERTEX_INPUT_RATE_INSTANCE:VK_VERTEX_INPUT_RATE_VERTEX);
                if(format.getStepRate()>0)divisors.get(divisorCount++).binding(binding).divisor(format.getStepRate());
            }
            var vertexAttributes=VkVertexInputAttributeDescription.calloc(attributes.size(),stack);
            for(int i=0;i<attributes.size();i++){var a=attributes.get(i);vertexAttributes.get(i).location(a.location()).binding(a.binding()).offset(a.offset()).format(a.format());}
            var vertexInput=VkPipelineVertexInputStateCreateInfo.calloc(stack).sType$Default().pVertexBindingDescriptions(vertexBuffers).pVertexAttributeDescriptions(vertexAttributes);
            if(divisorCount>0)vertexInput.pNext(VkPipelineVertexInputDivisorStateCreateInfoEXT.calloc(stack).sType$Default().pVertexBindingDivisors(divisors.limit(divisorCount)));
            boolean tessellated=stages.contains(Stage.TESS_CONTROL);
            var assembly=VkPipelineInputAssemblyStateCreateInfo.calloc(stack).sType$Default().topology(tessellated?VK_PRIMITIVE_TOPOLOGY_PATCH_LIST:VulkanConst.toVk(pipeline.getPrimitiveTopology()));
            var raster=VkPipelineRasterizationStateCreateInfo.calloc(stack).sType$Default().polygonMode(VulkanConst.toVk(pipeline.getPolygonMode()))
                .cullMode(pipeline.isCull()?VK_CULL_MODE_BACK_BIT:VK_CULL_MODE_NONE).frontFace(VK_FRONT_FACE_CLOCKWISE) /* Minecraft flips Y in its projection */.lineWidth(1);
            var depthState=VkPipelineDepthStencilStateCreateInfo.calloc(stack).sType$Default();var depth=pipeline.getDepthStencilState();
            if(depth!=null){
                raster.depthBiasEnable(depth.depthBiasConstant()!=0||depth.depthBiasScaleFactor()!=0).depthBiasConstantFactor(depth.depthBiasConstant()).depthBiasSlopeFactor(depth.depthBiasScaleFactor());
                depthState.depthTestEnable(true).depthWriteEnable(depth.writeDepth()).depthCompareOp(VulkanConst.toVk(depth.depthTest()));
            }
            List<ColorTargetState> targets=pipeline.getColorTargetStates();
            var blends=VkPipelineColorBlendAttachmentState.calloc(targets.size(),stack);var colorFormats=stack.mallocInt(targets.size());
            for(int i=0;i<targets.size();i++){
                var target=targets.get(i);var blend=blends.get(i).colorWriteMask(target==null?0:VulkanConst.toVk(target));
                if(target!=null&&target.blendFunction().isPresent())blend(blend,target.blendFunction().get());
                colorFormats.put(i,target==null?VK_FORMAT_UNDEFINED:VulkanConst.toVk(target.format()));
            }
            var rendering=VkPipelineRenderingCreateInfoKHR.calloc(stack).sType$Default().pColorAttachmentFormats(colorFormats).depthAttachmentFormat(VK_FORMAT_D32_SFLOAT);
            var info=VkGraphicsPipelineCreateInfo.calloc(1,stack).sType$Default().pStages(stageInfos).pVertexInputState(vertexInput).pInputAssemblyState(assembly)
                .pRasterizationState(raster).pDepthStencilState(depthState).pColorBlendState(VkPipelineColorBlendStateCreateInfo.calloc(stack).sType$Default().pAttachments(blends))
                .pViewportState(VkPipelineViewportStateCreateInfo.calloc(stack).sType$Default().viewportCount(1).scissorCount(1))
                .pMultisampleState(VkPipelineMultisampleStateCreateInfo.calloc(stack).sType$Default().rasterizationSamples(VK_SAMPLE_COUNT_1_BIT))
                .pDynamicState(VkPipelineDynamicStateCreateInfo.calloc(stack).sType$Default().pDynamicStates(stack.ints(VK_DYNAMIC_STATE_SCISSOR,VK_DYNAMIC_STATE_VIEWPORT)))
                .layout(pipelineLayout).pNext(rendering.address());
            if(tessellated){
                int points=switch(pipeline.getPrimitiveTopology()){case POINTS->1;case LINES,DEBUG_LINES,DEBUG_LINE_STRIP->2;default->3;};
                var origin=VkPipelineTessellationDomainOriginStateCreateInfo.calloc(stack).sType$Default().domainOrigin(VK_TESSELLATION_DOMAIN_ORIGIN_LOWER_LEFT);
                info.pTessellationState(VkPipelineTessellationStateCreateInfo.calloc(stack).sType$Default().patchControlPoints(points).pNext(origin.address()));
            }
            long driverCache=device instanceof NativePipelineCache native_?native_.lumen$driverCache():0;
            check(vkCreateGraphicsPipelines(vk,driverCache,info,null,pointer),"Pipeline "+name);withDepth=pointer.get(0);
            // Minecraft's passes select the variant matching their depth attachment.
            if(depth==null){rendering.depthAttachmentFormat(VK_FORMAT_UNDEFINED);check(vkCreateGraphicsPipelines(vk,driverCache,info,null,pointer),"Pipeline "+name);withoutDepth=pointer.get(0);}
            return new VulkanRenderPipeline(device,withDepth,withoutDepth,pipelineLayout,setLayout,shaderModules,List.copyOf(uniforms));
        }catch(RuntimeException|Error failure){
            if(withoutDepth!=0)vkDestroyPipeline(vk,withoutDepth,null);
            if(withDepth!=0)vkDestroyPipeline(vk,withDepth,null);
            for(int i=0;i<shaderModules.size();i++)vkDestroyShaderModule(vk,shaderModules.getLong(i),null);
            if(pipelineLayout!=0)vkDestroyPipelineLayout(vk,pipelineLayout,null);
            if(setLayout!=0)vkDestroyDescriptorSetLayout(vk,setLayout,null);
            throw failure;
        }
    }
    private static void blend(VkPipelineColorBlendAttachmentState state,BlendFunction function){
        state.blendEnable(true).colorBlendOp(VulkanConst.toVk(function.color().op())).alphaBlendOp(VulkanConst.toVk(function.alpha().op()))
            .srcColorBlendFactor(VulkanConst.toVk(function.color().sourceFactor())).dstColorBlendFactor(VulkanConst.toVk(function.color().destFactor()))
            .srcAlphaBlendFactor(VulkanConst.toVk(function.alpha().sourceFactor())).dstAlphaBlendFactor(VulkanConst.toVk(function.alpha().destFactor()));
    }
}
