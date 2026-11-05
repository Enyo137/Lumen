package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.*;
import java.util.*;
import org.enyo.lumen.client.pack.NativeShaderPack;
import org.enyo.lumen.mixin.client.*;
import org.lwjgl.system.*;
import org.lwjgl.util.vma.*;
import org.lwjgl.vulkan.*;
import static org.lwjgl.vulkan.VK12.*;

/** Storage work is recorded on Minecraft's graphics/compute queue, with deferred lifetime. */
public final class ComputeGraph implements AutoCloseable {
    private static final Map<RenderPipeline,ComputeGraph> GRAPHICS=new WeakHashMap<>();
    private final NativeShaderPack pack;
    private final Map<String,String> imageVariants;
    private final VulkanDevice device;
    private final Map<String,Image> images=new LinkedHashMap<>();
    private final Map<Integer,com.mojang.renderpearl.api.buffers.GpuBuffer> storageBuffers=new LinkedHashMap<>();
    private final Map<NativeShaderPack.Compute,Program> programs=new IdentityHashMap<>();
    private long layout,pool,set,computeUniformLayout,sampler,linearSampler,meshLayout;
    private long computeSamplerLayout;
    // Derived from pack sources once; previously rescanned with a regex on every dispatch.
    private Set<String> computeStorageInputs=Set.of();
    private List<String> computeSamplerNames=List.of();
    @FunctionalInterface interface InputResolver { com.mojang.renderpearl.api.textures.GpuTextureView resolve(String source,boolean sampled); }
    private InputResolver inputResolver;
    private java.util.function.Function<NativeShaderPack.Input,com.mojang.renderpearl.api.textures.GpuSampler> inputSampler;
    private java.util.function.Consumer<String> inputWritten=ignored->{};
    void inputWritten(java.util.function.Consumer<String> callback){inputWritten=callback;}
    private int viewportWidth=1,viewportHeight=1;
    void inputs(int width,int height,InputResolver resolver,java.util.function.Function<NativeShaderPack.Input,com.mojang.renderpearl.api.textures.GpuSampler> samplers){viewportWidth=width;viewportHeight=height;inputResolver=resolver;inputSampler=samplers;}
    private com.mojang.renderpearl.api.buffers.GpuBuffer voxelUniform;
    private com.mojang.renderpearl.api.buffers.GpuBuffer shadowUniform,emptyShadow;
    private org.joml.Vector3d origin;
    private int frame;
    private Object dataWorld;
    void releaseWorld() {
        dataWorld = null;
        if (blocks != null) blocks.releaseWorld();
        if (legacyMaterials != null) legacyMaterials.releaseWorld();
    }
    private boolean closed;
    private long meshAlignment,meshRangeLimit;
    private int maxImage2D;
    private record MeshSlice(com.mojang.renderpearl.api.buffers.GpuBuffer buffer,long offset,long range){}
    private static final class MeshPool {final long handle;int allocated;MeshPool(long handle){this.handle=handle;}}
    private record MeshBinding(long set,MeshPool pool){}
    private final Map<MeshSlice,MeshBinding> meshBindings=new HashMap<>();
    private final List<MeshPool> meshPools=new ArrayList<>();
    private BlockVolume blocks;
    private LegacyMaterialVolume legacyMaterials;
    private final java.util.ArrayDeque<NativeShaderPack.Pass> pendingPrograms = new java.util.ArrayDeque<>();
    private int programTotal;
    public ComputeGraph(NativeShaderPack pack) {
        this(pack, false);
    }
    ComputeGraph(NativeShaderPack pack, boolean incremental) {
        this.pack=pack;
        imageVariants=StorageShader.imageViews(pack);
        device=(VulkanDevice)((GpuDeviceAccessor)RenderSystem.getDevice()).lumen$getBackend();
        try {
            try(var stack=MemoryStack.stackPush()) {
                var features=VkPhysicalDeviceFeatures.calloc(stack);
                vkGetPhysicalDeviceFeatures(device.vkDevice().getPhysicalDevice(),features);
                if(pack.images().values().stream().anyMatch(i->i.geometryWrites())&&!features.fragmentStoresAndAtomics())throw new IllegalStateException("GPU lacks fragment storage writes.");
                if(pack.images().values().stream().anyMatch(i->i.geometryWrites())&&!features.vertexPipelineStoresAndAtomics())throw new IllegalStateException("GPU lacks vertex-stage storage writes.");
                if(pack.images().values().stream().anyMatch(i->i.format().equals("R8_UINT"))&&!features.shaderStorageImageExtendedFormats())throw new IllegalStateException("GPU lacks R8_UINT storage-image extended formats.");
                var properties=VkPhysicalDeviceProperties.calloc(stack);vkGetPhysicalDeviceProperties(device.vkDevice().getPhysicalDevice(),properties);
                var limits=properties.limits();int count=pack.images().size();
                maxImage2D=limits.maxImageDimension2D();
                meshAlignment=limits.minStorageBufferOffsetAlignment();meshRangeLimit=Integer.toUnsignedLong(limits.maxStorageBufferRange());
                var window=net.minecraft.client.Minecraft.getInstance().getWindow();
                var buffers=org.enyo.lumen.client.pack.LegacyResources.buffers(pack,window.getWidth(),window.getHeight());
                if(buffers.size()>limits.maxPerStageDescriptorStorageBuffers()||buffers.size()>limits.maxDescriptorSetStorageBuffers())throw new IllegalStateException("Original buffer descriptors exceed GPU limits");
                for(var entry:buffers.entrySet()){
                    if(entry.getValue()>meshRangeLimit)throw new IllegalStateException("Original buffer exceeds GPU storage range");
                    storageBuffers.put(entry.getKey(),createStorageBuffer(entry.getKey(),entry.getValue()));
                }
                if(count+imageVariants.size()>limits.maxPerStageDescriptorStorageImages()||count+imageVariants.size()>limits.maxDescriptorSetStorageImages()||count>limits.maxPerStageDescriptorSamplers())throw new IllegalStateException("Storage image descriptors exceed this GPU's limits.");
                int dimension=properties.limits().maxImageDimension3D();
                for(String name:StorageShader.names(pack)) {
                    var spec=pack.images().get(name);
                    if(spec.relative())spec=spec.resolve(window.getWidth(),window.getHeight());
                    if(name.equals(LegacyMaterialVolume.CELLS)){
                        int width=Math.min(maxImage2D,16384),radius=net.minecraft.client.Minecraft.getInstance().options.renderDistance().get()+1;
                        int requested=Math.min(32768,Math.max(LegacyMaterialVolume.SLOTS,(2*radius+1)*(2*radius+1)*8));
                        int pages=Math.min(width*(maxImage2D/4096),Integer.highestOneBit(requested-1)<<1),height=(pages*4096+width-1)/width;
                        spec=new NativeShaderPack.StorageImage(spec.format(),width,height,1,spec.persistent(),spec.clearEachFrame(),spec.geometryWrites(),spec.linear());
                    }
                    int imageLimit=switch(spec.dimensions()){case 1->limits.maxImageDimension1D();case 2->limits.maxImageDimension2D();default->dimension;};
                    if(Math.max(spec.width(),Math.max(spec.height(),spec.depth()))>imageLimit)throw new IllegalStateException("Storage image exceeds GPU dimension limit: "+name);
                    images.put(name,new Image(name,spec));
                }
                createDescriptors(stack);
            }
            voxelUniform=RenderSystem.getDevice().createBuffer(()->"Lumen voxel frame",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,48);
            emptyShadow=RenderSystem.getDevice().createBuffer(()->"Lumen inactive compute shadow",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_UNIFORM|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,176);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(emptyShadow.slice(),java.nio.ByteBuffer.allocateDirect(176));
            for(var pass:pack.passes())if(pass.compute()!=null)pendingPrograms.add(pass);
            programTotal = pendingPrograms.size();
            prewarmPrograms();
            if (!incremental) while (!prepareProgramStep()) { }
            if(pack.materials()!=null&&pack.materials().worldData()!=null)blocks=new BlockVolume(pack.materials());
            if(pack.legacy()!=null&&pack.images().containsKey(LegacyMaterialVolume.SECTIONS)){
                var cells=images.get(LegacyMaterialVolume.CELLS).spec;
                legacyMaterials=new LegacyMaterialVolume(pack.legacy().properties(),cells.width(),cells.height());
            }
        } catch(RuntimeException e){close();throw e;}
    }
    boolean programsPrepared() { return pendingPrograms.isEmpty(); }
    float programProgress() { return programTotal == 0 ? 1 : (float)(programTotal - pendingPrograms.size()) / programTotal; }
    /** Compile every pending compute program on the worker pool; render-thread steps then only create pipelines. */
    void prewarmPrograms() {
        for (var pass : pendingPrograms) ShaderBinaryCache.runtime().prewarmCompute(pass.name(), StorageShader.decorate(pass.compute().source(), pack, pass.compute()));
    }
    boolean prepareProgramStep() {
        if (!pendingPrograms.isEmpty()) {
            var pass = pendingPrograms.removeFirst();
            programs.put(pass.compute(), new Program(pass.name(), pass.compute()));
        }
        return programsPrepared();
    }
    public static ComputeGraph graphics(RenderPipeline pipeline){return GRAPHICS.get(pipeline);}
    public int descriptorImageCount(){return images.size();}
    void register(RenderPipeline pipeline){GRAPHICS.put(pipeline,this);}
    void shadowUniform(com.mojang.renderpearl.api.buffers.GpuBuffer buffer){shadowUniform=buffer;}
    public long layout(){return layout;}
    public long meshLayout(){return meshLayout;}
    int maxImage2D(){return maxImage2D;}
    int imageWidth(String name){return images.get(name).spec.width();}
    boolean hasImage(String name){return images.containsKey(name);}
    int imageHeight(String name){return images.get(name).spec.height();}
    /** Grow streamed engine data without rewriting descriptor sets still used by queued draws. */
    void growImage(String name,int width,int height){
        replaceImage(name,width,height,true);
    }
    void resizeImages(int width,int height){
        boolean changed=false;for(var entry:org.enyo.lumen.client.pack.LegacyResources.buffers(pack,width,height).entrySet()){
            var old=storageBuffers.get(entry.getKey());if(old.size()!=entry.getValue()){
                if(entry.getValue()>meshRangeLimit)throw new IllegalStateException("Resized buffer exceeds GPU storage range");
                storageBuffers.put(entry.getKey(),createStorageBuffer(entry.getKey(),entry.getValue()));old.close();changed=true;
            }
        }
        if(changed)try(var stack=MemoryStack.stackPush()){refreshStorageDescriptors(stack);}
        pack.images().forEach((name,spec)->{if(spec.relative()){var resolved=spec.resolve(width,height);var old=images.get(name).spec;if(old.width()!=resolved.width()||old.height()!=resolved.height())replaceImage(name,resolved.width(),resolved.height(),false);}});
    }
    private com.mojang.renderpearl.api.buffers.GpuBuffer createStorageBuffer(int binding,long bytes){
        var buffer=RenderSystem.getDevice().createBuffer(()->"Lumen original buffer "+binding,com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_VERTEX|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_SRC,bytes);
        vkCmdFillBuffer(commands(),((VulkanGpuBuffer)buffer).vkBuffer(),0,buffer.size(),0);
        byte[] initial=org.enyo.lumen.client.pack.LegacyResources.bufferDefinitions(pack).get(binding).initial();
        if(initial.length>0){var data=java.nio.ByteBuffer.allocateDirect((initial.length+3)&~3);data.put(initial);data.position(0);RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(0,data.remaining()),data);}
        return buffer;
    }
    private void replaceImage(String name,int width,int height,boolean preserve){
        var old=images.get(name);var spec=old.spec;
        if(width<=0||height<=0||preserve&&(width<spec.width()||height<spec.height())||width>maxImage2D||height>maxImage2D||spec.depth()!=1)throw new IllegalArgumentException("Invalid storage image size");
        var replacement=new Image(name,new NativeShaderPack.StorageImage(spec.format(),width,height,1,spec.persistent(),spec.clearEachFrame(),spec.geometryWrites(),spec.linear()));
        try(var stack=MemoryStack.stackPush()){
            var command=commands();barrier(command,stack);var region=VkImageCopy.calloc(1,stack);
            region.srcSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);region.dstSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            region.extent().set(spec.width(),spec.height(),1);
            if(preserve)vkCmdCopyImage(command,old.handle,VK_IMAGE_LAYOUT_GENERAL,replacement.handle,VK_IMAGE_LAYOUT_GENERAL,region);barrier(command,stack);
            images.put(name,replacement);refreshStorageDescriptors(stack);
            if(old.upload!=null)old.upload.close();device.createCommandEncoder().queueForDestroy(old);
        }
    }
    private void refreshStorageDescriptors(MemoryStack stack){
            long previousPool=pool;
            int count=images.size();var sizes=VkDescriptorPoolSize.calloc(storageBuffers.isEmpty()?3:4,stack);
            sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(Math.max(1,count+imageVariants.size()));sizes.get(1).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(Math.max(1,count));sizes.get(2).type(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1);
            if(!storageBuffers.isEmpty())sizes.get(3).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(storageBuffers.size());
            var pointer=stack.mallocLong(1);
            check(vkCreateDescriptorPool(device.vkDevice(),VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(1).pPoolSizes(sizes),null,pointer),"Grow storage descriptor pool");pool=pointer.get(0);
            check(vkAllocateDescriptorSets(device.vkDevice(),VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(pool).pSetLayouts(stack.longs(layout)),pointer),"Grow storage descriptor set");set=pointer.get(0);
            var writes=VkWriteDescriptorSet.calloc(count*2+1+storageBuffers.size()+imageVariants.size(),stack);int i=0;
            for(var image:images.values()){
                for(int offset:new int[]{0,count}){
                    var info=VkDescriptorImageInfo.calloc(1,stack).imageView(image.view).imageLayout(VK_IMAGE_LAYOUT_GENERAL).sampler(offset==0?0:image.spec.linear()?linearSampler:sampler);
                    writes.get(i+offset).sType$Default().dstSet(set).dstBinding(i+offset).descriptorType(offset==0?VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(1).pImageInfo(info);
                }i++;
            }
            var uniform=VkDescriptorBufferInfo.calloc(1,stack).buffer(((VulkanGpuBuffer)voxelUniform).vkBuffer()).offset(0).range(48);
            writes.get(count*2).sType$Default().dstSet(set).dstBinding(count*2).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1).pBufferInfo(uniform);
            int bufferIndex=0;for(var buffer:storageBuffers.values()){
                var info=VkDescriptorBufferInfo.calloc(1,stack).buffer(((VulkanGpuBuffer)buffer).vkBuffer()).offset(0).range(buffer.size());
                writes.get(count*2+1+bufferIndex).sType$Default().dstSet(set).dstBinding(count*2+1+bufferIndex).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1).pBufferInfo(info);bufferIndex++;
            }
            writeImageVariants(writes,count*2+1+storageBuffers.size(),stack);
            vkUpdateDescriptorSets(device.vkDevice(),writes,null);
            device.createCommandEncoder().queueForDestroy(()->vkDestroyDescriptorPool(device.vkDevice(),previousPool,null));
    }
    private VkCommandBuffer commands(){return ((VulkanCommandsAccessor)device.createCommandEncoder()).lumen$commands();}
    private static void check(int result,String action){if(result!=VK_SUCCESS)throw new IllegalStateException(action+" failed: Vulkan "+result);}
    private void writeImageVariants(VkWriteDescriptorSet.Buffer writes,int start,MemoryStack stack){
        int index=0;for(var entry:imageVariants.entrySet()){
            String name=entry.getKey().substring(0,entry.getKey().indexOf('@'));
            var image=images.get(name);var info=VkDescriptorImageInfo.calloc(1,stack).imageView(image.variants.get(entry.getValue())).imageLayout(VK_IMAGE_LAYOUT_GENERAL);
            writes.get(start+index).sType$Default().dstSet(set).dstBinding(images.size()*2+1+storageBuffers.size()+index).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(1).pImageInfo(info);index++;
        }
    }
    private void createDescriptors(MemoryStack stack) {
        int count=images.size();
        var bindings=VkDescriptorSetLayoutBinding.calloc(count*2+1+storageBuffers.size()+imageVariants.size(),stack);
        for(int i=0;i<count*2;i++)bindings.get(i).binding(i).descriptorCount(1).descriptorType(i<count?VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).stageFlags(VK_SHADER_STAGE_ALL_GRAPHICS|VK_SHADER_STAGE_COMPUTE_BIT);
        bindings.get(count*2).binding(count*2).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).stageFlags(VK_SHADER_STAGE_ALL_GRAPHICS|VK_SHADER_STAGE_COMPUTE_BIT);
        for(int i=0;i<storageBuffers.size();i++)bindings.get(count*2+1+i).binding(count*2+1+i).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).stageFlags(VK_SHADER_STAGE_ALL_GRAPHICS|VK_SHADER_STAGE_COMPUTE_BIT);
        for(int i=0;i<imageVariants.size();i++)bindings.get(count*2+1+storageBuffers.size()+i).binding(count*2+1+storageBuffers.size()+i).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).stageFlags(VK_SHADER_STAGE_ALL_GRAPHICS|VK_SHADER_STAGE_COMPUTE_BIT);
        var pointer=stack.mallocLong(1);
        check(vkCreateDescriptorSetLayout(device.vkDevice(),VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(bindings),null,pointer),"Storage descriptor layout");layout=pointer.get(0);
        var sizes=VkDescriptorPoolSize.calloc((count==0?1:3)+(storageBuffers.isEmpty()?0:1),stack);
        if(count>0){
            sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(count+imageVariants.size());
            sizes.get(1).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(count);
        }
        sizes.get(count==0?0:2).type(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1);
        if(!storageBuffers.isEmpty())sizes.get(count==0?1:3).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(storageBuffers.size());
        check(vkCreateDescriptorPool(device.vkDevice(),VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(1).pPoolSizes(sizes),null,pointer),"Storage descriptor pool");pool=pointer.get(0);
        check(vkAllocateDescriptorSets(device.vkDevice(),VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(pool).pSetLayouts(stack.longs(layout)),pointer),"Storage descriptor set");set=pointer.get(0);
        check(vkCreateSampler(device.vkDevice(),VkSamplerCreateInfo.calloc(stack).sType$Default().magFilter(VK_FILTER_NEAREST).minFilter(VK_FILTER_NEAREST).mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST).addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE),null,pointer),"Storage sampler");sampler=pointer.get(0);
        check(vkCreateSampler(device.vkDevice(),VkSamplerCreateInfo.calloc(stack).sType$Default().magFilter(VK_FILTER_LINEAR).minFilter(VK_FILTER_LINEAR).mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST).addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE),null,pointer),"Linear storage sampler");linearSampler=pointer.get(0);
        var writes=VkWriteDescriptorSet.calloc(count*2+storageBuffers.size()+imageVariants.size(),stack);int i=0;
        for(var image:images.values()) {
            for(int offset:new int[]{0,count}) {
                var info=VkDescriptorImageInfo.calloc(1,stack).imageView(image.view).imageLayout(VK_IMAGE_LAYOUT_GENERAL).sampler(offset==0?0:image.spec.linear()?linearSampler:sampler);
                writes.get(i+offset).sType$Default().dstSet(set).dstBinding(i+offset).descriptorType(offset==0?VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(1).pImageInfo(info);
            }
            i++;
        }
        int bufferIndex=0;for(var buffer:storageBuffers.values()){
            var info=VkDescriptorBufferInfo.calloc(1,stack).buffer(((VulkanGpuBuffer)buffer).vkBuffer()).offset(0).range(buffer.size());
            writes.get(count*2+bufferIndex).sType$Default().dstSet(set).dstBinding(count*2+1+bufferIndex).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1).pBufferInfo(info);bufferIndex++;
        }
        writeImageVariants(writes,count*2+storageBuffers.size(),stack);
        vkUpdateDescriptorSets(device.vkDevice(),writes,null);
        int uniformCount=pack.legacy()==null?6:8;
        var uniformBindings=VkDescriptorSetLayoutBinding.calloc(uniformCount,stack);
        for(i=0;i<uniformCount;i++)uniformBindings.get(i).binding(i).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
        check(vkCreateDescriptorSetLayout(device.vkDevice(),VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(uniformBindings),null,pointer),"Compute uniform layout");computeUniformLayout=pointer.get(0);
        var storageInputs=StorageShader.computeImages(pack);var samplerNames=StorageShader.computeSamplers(pack);computeStorageInputs=storageInputs;computeSamplerNames=samplerNames;var samplerBindings=VkDescriptorSetLayoutBinding.calloc(samplerNames.size(),stack);
        for(i=0;i<samplerNames.size();i++)samplerBindings.get(i).binding(i).descriptorCount(1).descriptorType(storageInputs.contains(samplerNames.get(i))?VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
        check(vkCreateDescriptorSetLayout(device.vkDevice(),VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(samplerBindings),null,pointer),"Compute sampler layout");computeSamplerLayout=pointer.get(0);
        if(pack.legacy()!=null){
            var meshBindings=VkDescriptorSetLayoutBinding.calloc(1,stack).binding(0).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).stageFlags(VK_SHADER_STAGE_VERTEX_BIT);
            // Minecraft already owns the pipeline's push-descriptor set (set 0).
            check(vkCreateDescriptorSetLayout(device.vkDevice(),VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(meshBindings),null,pointer),"Legacy mesh layout");meshLayout=pointer.get(0);
        }
    }
    public void bindGraphics(VkCommandBuffer command,long pipelineLayout) {
        if(closed)throw new IllegalStateException("Retired voxel graph is still referenced by a draw.");
        try(var stack=MemoryStack.stackPush()){vkCmdBindDescriptorSets(command,VK_PIPELINE_BIND_POINT_GRAPHICS,pipelineLayout,1,stack.longs(set),null);}
    }
    public void bindMesh(VkCommandBuffer command,VulkanRenderPipeline pipeline,com.mojang.renderpearl.api.buffers.GpuBufferSlice slice,int quadOrigin,RenderPipeline logical){
        if(slice==null)throw new IllegalStateException("Original geometry shader has no native vertex buffer");
        if(meshLayout==0)throw new IllegalStateException("Legacy mesh descriptor layout is unavailable");
        if(slice.offset()%4!=0)throw new IllegalStateException("Native vertex buffer slice is not word aligned");
        try(var stack=MemoryStack.stackPush()){
            // Streaming buffers submit different slices every frame. One descriptor
            // for their backing buffer avoids allocating a set for every new model.
            long aligned=slice.buffer().size()<=meshRangeLimit?0:slice.offset()/meshAlignment*meshAlignment;
            long range=slice.buffer().size()<=meshRangeLimit?slice.buffer().size():slice.length()+slice.offset()-aligned;
            if(range>meshRangeLimit)throw new IllegalStateException("Native mesh exceeds GPU storage-buffer range");
            var key=new MeshSlice(slice.buffer(),aligned,range);
            var binding=meshBindings.computeIfAbsent(key,this::allocateMeshBinding);
            vkCmdBindDescriptorSets(command,VK_PIPELINE_BIND_POINT_GRAPHICS,pipeline.pipelineLayout(),2,stack.longs(binding.set()),null);
            // Lumen pipeline layouts declare one push-constant range for every stage.
            vkCmdPushConstants(command,pipeline.pipelineLayout(),VK_SHADER_STAGE_ALL,64,stack.ints((int)((slice.offset()-aligned)/4),quadOrigin));
        }
    }
    private MeshBinding allocateMeshBinding(MeshSlice slice){
        try(var stack=MemoryStack.stackPush()){
            var pointer=stack.mallocLong(1);
            MeshPool owner=null;for(var candidate:meshPools)if(candidate.allocated<1024){owner=candidate;break;}
            if(owner==null){
                var size=VkDescriptorPoolSize.calloc(1,stack).type(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1024);
                check(vkCreateDescriptorPool(device.vkDevice(),VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().flags(VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT).maxSets(1024).pPoolSizes(size),null,pointer),"Legacy mesh descriptor pool");
                owner=new MeshPool(pointer.get(0));meshPools.add(owner);
            }
            check(vkAllocateDescriptorSets(device.vkDevice(),VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(owner.handle).pSetLayouts(stack.longs(meshLayout)),pointer),"Legacy mesh descriptor set");
            long descriptor=pointer.get(0);owner.allocated++;
            var buffer=VkDescriptorBufferInfo.calloc(1,stack).buffer(((VulkanGpuBuffer)slice.buffer()).vkBuffer()).offset(slice.offset()).range(slice.range());
            var write=VkWriteDescriptorSet.calloc(1,stack).sType$Default().dstSet(descriptor).dstBinding(0).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER).descriptorCount(1).pBufferInfo(buffer);
            vkUpdateDescriptorSets(device.vkDevice(),write,null);return new MeshBinding(descriptor,owner);
        }
    }
    private void retireClosedMeshBindings(){
        var iterator=meshBindings.entrySet().iterator();
        while(iterator.hasNext()){
            var entry=iterator.next();if(!entry.getKey().buffer().isClosed())continue;
            var binding=entry.getValue();iterator.remove();
            device.createCommandEncoder().queueForDestroy(()->{
                if(closed)return; // The deferred pool destruction owns every remaining set.
                try(var stack=MemoryStack.stackPush()){check(vkFreeDescriptorSets(device.vkDevice(),binding.pool().handle,stack.longs(binding.set())),"Retire legacy mesh descriptor");binding.pool().allocated--;}
            });
        }
    }
    void beginFrame(FrameContext context,boolean reset,FrameUniforms uniforms) {
        retireClosedMeshBindings();
        boolean dataReset=dataWorld!=context.worldIdentity();dataWorld=context.worldIdentity();
        var next=blocks==null?new org.joml.Vector3d(Math.floor(context.camera().x),Math.floor(context.camera().y),Math.floor(context.camera().z)):
            new org.joml.Vector3d(BlockVolume.alignedOrigin(context.camera().x),BlockVolume.alignedOrigin(context.camera().y),BlockVolume.alignedOrigin(context.camera().z));
        boolean initial=origin==null;
        try(var stack=MemoryStack.stackPush()) {
            var bytes=stack.malloc(48);
            bytes.putFloat((float)(context.camera().x-next.x)).putFloat((float)(context.camera().y-next.y)).putFloat((float)(context.camera().z-next.z)).putFloat(0);
            bytes.putFloat(origin==null?0:(float)(next.x-origin.x)).putFloat(origin==null?0:(float)(next.y-origin.y)).putFloat(origin==null?0:(float)(next.z-origin.z)).putFloat(0);
            bytes.putInt(frame).putInt(reset||initial?0:1).putInt(0).putInt(0).flip();
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(voxelUniform.slice(),bytes);
            // The set never changes after its initial write; the native buffer upload owns synchronization.
            if(frame==0) {
                var info=VkDescriptorBufferInfo.calloc(1,stack).buffer(((VulkanGpuBuffer)voxelUniform).vkBuffer()).offset(0).range(48);
                var write=VkWriteDescriptorSet.calloc(1,stack).sType$Default().dstSet(set).dstBinding(images.size()*2).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1).pBufferInfo(info);
                vkUpdateDescriptorSets(device.vkDevice(),write,null);
            }
            // writeToBuffer just emitted renderpearl's full read/write barrier.
            // No GPU command intervenes before these clears; retain the barrier after them.
            for(var entry:images.entrySet()){
                var image=entry.getValue();boolean engineData=entry.getKey().startsWith("legacy_material_")||entry.getKey().startsWith("lumen_blocks")||entry.getKey().equals("lumen_materials")||entry.getKey().equals("lumen_attributes")||entry.getKey().startsWith("lumen_quad");
                if((engineData?dataReset:reset)||initial||!image.spec.persistent()||image.spec.clearEachFrame())image.clear(commands(),stack);
            }
            barrier(commands(),stack);
        }
        origin=next; frame++;
        long uploads=blocks==null?0:blocks.uploads;
        if(blocks!=null)blocks.update(this,context,dataReset||initial);
        if(legacyMaterials!=null)legacyMaterials.update(this,context,dataReset||initial);
        boolean worldChanged=reset||initial||blocks!=null&&uploads!=blocks.uploads;
        for(var pass:pack.passes())if(pass.compute()!=null&&pass.compute().beforeWorld()&&(!pass.compute().onWorldDataChange()||worldChanged))dispatch(pass.compute(),uniforms);
        barrier();
    }
    void dispatch(NativeShaderPack.Compute spec,FrameUniforms uniforms) {
        // Iris permits a zero viewport scale to disable a compute program in
        // dimensions where its resources are not used.
        if(!spec.renderScale().isEmpty()&&(spec.renderScale().get(0)==0||spec.renderScale().get(1)==0))return;
        var program=programs.get(spec);
        try(var stack=MemoryStack.stackPush()) {
            // Minecraft's encoder ends every render pass, copy, clear and buffer write with a
            // full memory barrier, and Lumen's own storage commands end with one too, so no
            // leading barrier is needed here.
            var command=commands();
            vkCmdBindPipeline(command,VK_PIPELINE_BIND_POINT_COMPUTE,program.pipeline);
            vkCmdBindDescriptorSets(command,VK_PIPELINE_BIND_POINT_COMPUTE,program.pipelineLayout,1,stack.longs(set),null);
            bindComputeInputs(program,command,stack);
            var buffers=new ArrayList<com.mojang.renderpearl.api.buffers.GpuBufferSlice>(uniforms.computeBuffers());buffers.add((shadowUniform==null?emptyShadow:shadowUniform).slice());buffers.add(uniforms.environmentBuffer().slice());if(pack.legacy()!=null){buffers.add(uniforms.customBuffer().slice());buffers.add(uniforms.legacyBuffer().slice());}var writes=VkWriteDescriptorSet.calloc(buffers.size(),stack);
            for(int i=0;i<buffers.size();i++) {
                var buffer=buffers.get(i);
                var info=VkDescriptorBufferInfo.calloc(1,stack).buffer(((VulkanGpuBuffer)buffer.buffer()).vkBuffer()).offset(buffer.offset()).range(buffer.length());
                writes.get(i).sType$Default().dstBinding(i).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1).pBufferInfo(info);
            }
            KHRPushDescriptor.vkCmdPushDescriptorSetKHR(command,VK_PIPELINE_BIND_POINT_COMPUTE,program.pipelineLayout,0,writes);
            for(int iteration=0;iteration<spec.iterations();iteration++) {
                vkCmdPushConstants(command,program.pipelineLayout,VK_SHADER_STAGE_COMPUTE_BIT,0,stack.ints(iteration,frame-1,spec.iterations(),0));
                int x=spec.groups().get(0),y=spec.groups().get(1),z=spec.groups().get(2);
                if(!spec.renderScale().isEmpty()){
                    boolean shadowStage=program.shadowStage;
                    int width=shadowStage?pack.shadow().resolution():viewportWidth,height=shadowStage?pack.shadow().resolution():viewportHeight;
                    x=Math.max(1,(int)Math.ceil(width*spec.renderScale().get(0)/program.local[0]));
                    y=Math.max(1,(int)Math.ceil(height*spec.renderScale().get(1)/program.local[1]));z=1;
                    if(x>program.maxGroups[0]||y>program.maxGroups[1])throw new IllegalArgumentException("Viewport compute dispatch exceeds GPU limits");
                }
                vkCmdDispatch(command,x,y,z);
                // Iterations only feed each other; graphics and transfers wait for the final full barrier.
                if(iteration+1<spec.iterations())computeBarrier(command,stack);else barrier(command,stack);
            }
        }
        // Storage bindings may write through aliases/functions; conservatively dirty every bound image.
        for(int i=0;i<program.inputNames.length;i++)if(computeStorageInputs.contains(program.inputNames[i]))inputWritten.accept(program.inputs[i].source());
    }
    com.mojang.renderpearl.api.buffers.GpuBuffer storageBuffer(int binding){return storageBuffers.get(binding);}
    public void barrier(){try(var stack=MemoryStack.stackPush()){barrier(commands(),stack);}}
    /**
     * Texture descriptor sets are written once and never updated, then reused while the same
     * view and sampler objects are bound. Ping-pong targets alternate between a few sets.
     */
    private void bindComputeInputs(Program program,VkCommandBuffer command,MemoryStack stack){
        int count=program.inputNames.length;
        if(count==0)return;if(inputResolver==null)throw new IllegalStateException("Compute texture inputs are unavailable");
        var bound=new Object[count*2];
        for(int i=0;i<count;i++){bound[i*2]=inputResolver.resolve(program.inputs[i].source(),!computeStorageInputs.contains(program.inputNames[i]));bound[i*2+1]=inputSampler.apply(program.inputs[i]);}
        var key=Arrays.asList(bound);var cached=program.textureSets.get(key);
        if(cached!=null&&key.stream().anyMatch(value->value instanceof com.mojang.renderpearl.api.textures.GpuTextureView view&&view.isClosed())){program.retire(key);cached=null;}
        if(cached==null){cached=createTextureSet(program,bound,stack);program.textureSets.put(key,cached);program.evict();}
        vkCmdBindDescriptorSets(command,VK_PIPELINE_BIND_POINT_COMPUTE,program.pipelineLayout,2,stack.longs(cached.set()),null);
    }
    private record TextureSet(long pool,long set){}
    private TextureSet createTextureSet(Program program,Object[] bound,MemoryStack stack){
        var names=computeSamplerNames;var storageInputs=computeStorageInputs;var sizes=VkDescriptorPoolSize.calloc(2,stack);sizes.get(0).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(Math.max(1,names.size()-storageInputs.size()));sizes.get(1).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(Math.max(1,storageInputs.size()));
        var pointer=stack.mallocLong(1);check(vkCreateDescriptorPool(device.vkDevice(),VkDescriptorPoolCreateInfo.calloc(stack).sType$Default().maxSets(1).pPoolSizes(sizes),null,pointer),"Compute texture pool");long texturePool=pointer.get(0);
        try{
            check(vkAllocateDescriptorSets(device.vkDevice(),VkDescriptorSetAllocateInfo.calloc(stack).sType$Default().descriptorPool(texturePool).pSetLayouts(stack.longs(computeSamplerLayout)),pointer),"Compute textures");long textureSet=pointer.get(0);
            var writes=VkWriteDescriptorSet.calloc(program.inputNames.length,stack);
            for(int index=0;index<program.inputNames.length;index++){
                var view=(VulkanGpuTextureView)bound[index*2];var sampler=(VulkanGpuSampler)bound[index*2+1];String name=program.inputNames[index];
                var info=VkDescriptorImageInfo.calloc(1,stack).imageView(view.vkImageView()).imageLayout(VK_IMAGE_LAYOUT_GENERAL).sampler(sampler.vkSampler());
                writes.get(index).sType$Default().dstSet(textureSet).dstBinding(names.indexOf(name)).descriptorType(storageInputs.contains(name)?VK_DESCRIPTOR_TYPE_STORAGE_IMAGE:VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(1).pImageInfo(info);
            }
            vkUpdateDescriptorSets(device.vkDevice(),writes,null);
            return new TextureSet(texturePool,textureSet);
        }catch(RuntimeException e){device.createCommandEncoder().queueForDestroy(()->vkDestroyDescriptorPool(device.vkDevice(),texturePool,null));throw e;}
    }
    private void retireTextureSet(TextureSet retired){device.createCommandEncoder().queueForDestroy(()->vkDestroyDescriptorPool(device.vkDevice(),retired.pool(),null));}
    /** Full canonical image upload, synchronized on the native queue before consumers. */
    public void uploadImage(String name,java.nio.ByteBuffer data) {
        var image=images.get(name);if(image==null)throw new IllegalArgumentException(name);
        long size=(long)image.spec.width()*image.spec.height()*image.spec.depth()*com.mojang.renderpearl.api.GpuFormat.valueOf(image.spec.format()).blockSize();
        if(data.remaining()!=size)throw new IllegalArgumentException("Image upload size mismatch: "+name);
        if(image.upload==null)image.upload=RenderSystem.getDevice().createBuffer(()->"Lumen canonical "+name,com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_SRC|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,size);
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(image.upload.slice(),data);
        try(var stack=MemoryStack.stackPush()) {
            // The immediately preceding writeToBuffer supplies the full dependency,
            // including previous readers/writers of the destination image.
            var command=commands();var region=VkBufferImageCopy.calloc(1,stack);
            region.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);region.imageExtent().set(image.spec.width(),image.spec.height(),image.spec.depth());
            vkCmdCopyBufferToImage(command,((VulkanGpuBuffer)image.upload).vkBuffer(),image.handle,VK_IMAGE_LAYOUT_GENERAL,region);barrier(command,stack);
        }
    }
    /** Small dirty ranges avoid uploading the entire legacy material table. */
    public void uploadRegion(String name,int x,int y,int z,int width,int height,int depth,java.nio.ByteBuffer data){
        uploadRegions(name,data,List.of(new ImageRegion(x,y,z,width,height,depth,0)));
    }
    public record ImageRegion(int x,int y,int z,int width,int height,int depth,long offset){}
    /** One staging transfer and image-copy batch for all dirty rows of an image. */
    public void uploadRegions(String name,java.nio.ByteBuffer data,List<ImageRegion> regions){
        if(regions.isEmpty())return;
        var image=images.get(name);if(image==null)throw new IllegalArgumentException(name);
        int stride=com.mojang.renderpearl.api.GpuFormat.valueOf(image.spec.format()).blockSize();
        long bytes=data.remaining();
        for(var r:regions)if(r.width<1||r.height<1||r.depth<1||r.x<0||r.y<0||r.z<0||r.x+r.width>image.spec.width()||r.y+r.height>image.spec.height()||r.z+r.depth>image.spec.depth()||r.offset<0||r.offset%stride!=0||r.offset+(long)r.width*r.height*r.depth*stride>bytes)throw new IllegalArgumentException("Invalid image upload region");
        if(image.upload==null||image.upload.size()<bytes){if(image.upload!=null)image.upload.close();image.upload=RenderSystem.getDevice().createBuffer(()->"Lumen material region "+name,com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_SRC|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,bytes);}
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(image.upload.slice(0,bytes),data);
        // Dirty section eviction can produce thousands of rows. Keep copy metadata
        // bounded and off LWJGL's small thread-local stack, regardless of scene size.
        try(var copies=VkBufferImageCopy.calloc(Math.min(256,regions.size()));var stack=MemoryStack.stackPush()){
            // Same queue, immediately after writeToBuffer's full barrier. Keep
            // the trailing barrier for all consumers of the copied image regions.
            var command=commands();
            for(int first=0;first<regions.size();first+=copies.capacity()){
                int count=Math.min(copies.capacity(),regions.size()-first);copies.limit(count);
                for(int i=0;i<count;i++){var r=regions.get(first+i);var copy=copies.get(i);copy.bufferOffset(r.offset);copy.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);copy.imageOffset().set(r.x,r.y,r.z);copy.imageExtent().set(r.width,r.height,r.depth);}
                vkCmdCopyBufferToImage(command,((VulkanGpuBuffer)image.upload).vkBuffer(),image.handle,VK_IMAGE_LAYOUT_GENERAL,copies);
            }
            barrier(command,stack);
        }
    }
    boolean materialPreparationPending(){return legacyMaterials!=null&&legacyMaterials.pending();}
    boolean materialsReady(){return legacyMaterials==null||legacyMaterials.ready();}
    /** Drain another material batch without advancing temporal inputs or dispatching compute again. */
    void prepareMaterials(FrameContext context){if(legacyMaterials!=null&&!legacyMaterials.ready())legacyMaterials.update(this,context,false);}
    public int preparedMaterialSections(){return legacyMaterials==null?0:legacyMaterials.visitedSections;}
    public long materialPreparationNanos(){return legacyMaterials==null?0:legacyMaterials.preparationNanos;}
    public int meshDescriptorCount(){return meshBindings.size();}
    public long blockScanNanos(){return blocks==null?0:blocks.scanNanos;}
    public int residentBlocks(){return blocks==null?0:blocks.residentBlocks;}
    public int scannedBlocks(){return blocks==null?0:blocks.scannedBlocks;}
    public int cachedSections(){return blocks==null?0:blocks.cachedSections;}
    /** Complete image readback, including depth slices; callback runs after the native submit completes. */
    public void readImage(String name,java.util.function.Consumer<java.nio.ByteBuffer> callback) {
        var image=images.get(name);
        if(image==null)throw new IllegalArgumentException("Unknown storage image: "+name);
        int stride=com.mojang.renderpearl.api.GpuFormat.valueOf(image.spec.format()).blockSize();
        long size=(long)image.spec.width()*image.spec.height()*image.spec.depth()*stride;
        var buffer=RenderSystem.getDevice().createBuffer(()->"Lumen storage readback",com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_MAP_READ|com.mojang.renderpearl.api.buffers.GpuBuffer.USAGE_COPY_DST,size);
        try(var stack=MemoryStack.stackPush()) {
            var command=commands();barrier(command,stack);
            var copy=VkBufferImageCopy.calloc(1,stack);
            copy.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
            copy.imageExtent().set(image.spec.width(),image.spec.height(),image.spec.depth());
            vkCmdCopyImageToBuffer(command,image.handle,VK_IMAGE_LAYOUT_GENERAL,((VulkanGpuBuffer)buffer).vkBuffer(),copy);
            barrier(command,stack);
        }catch(RuntimeException e){buffer.close();throw e;}
        device.createCommandEncoder().queueForDestroy(()->{
            try(var mapped=buffer.map(true,false)){callback.accept(mapped.data().order(java.nio.ByteOrder.nativeOrder()));}finally{buffer.close();}
        });
    }
    private static void computeBarrier(VkCommandBuffer command,MemoryStack stack) {
        var memory=VkMemoryBarrier.calloc(1,stack).sType$Default().srcAccessMask(VK_ACCESS_SHADER_WRITE_BIT).dstAccessMask(VK_ACCESS_SHADER_READ_BIT|VK_ACCESS_SHADER_WRITE_BIT);
        vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT,0,memory,null,null);
    }
    private static void barrier(VkCommandBuffer command,MemoryStack stack) {
        var memory=VkMemoryBarrier.calloc(1,stack).sType$Default().srcAccessMask(VK_ACCESS_MEMORY_WRITE_BIT|VK_ACCESS_MEMORY_READ_BIT).dstAccessMask(VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT);
        vkCmdPipelineBarrier(command,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,memory,null,null);
    }
    private final class Image implements Destroyable {
        final Map<String,Long> variants=new TreeMap<>();
        final NativeShaderPack.StorageImage spec; long handle,allocation,view;
        com.mojang.renderpearl.api.buffers.GpuBuffer upload;
        Image(String name,NativeShaderPack.StorageImage spec) {
            this.spec=spec;
            try(var stack=MemoryStack.stackPush()) {
                int format=format(spec.format());
                var supported=VkFormatProperties.calloc(stack);vkGetPhysicalDeviceFormatProperties(device.vkDevice().getPhysicalDevice(),format,supported);
                if((supported.optimalTilingFeatures()&(VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT|VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT))!=(VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT|VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT))throw new IllegalStateException("GPU does not support sampled storage format: "+spec.format());
                if(spec.linear()&&(supported.optimalTilingFeatures()&VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT)==0)throw new IllegalStateException("GPU does not support linear filtering for "+spec.format());
                var info=VkImageCreateInfo.calloc(stack).sType$Default().imageType(switch(spec.dimensions()){case 1->VK_IMAGE_TYPE_1D;case 2->VK_IMAGE_TYPE_2D;default->VK_IMAGE_TYPE_3D;}).format(format).mipLevels(1).arrayLayers(1).samples(VK_SAMPLE_COUNT_1_BIT).tiling(VK_IMAGE_TILING_OPTIMAL).usage(VK_IMAGE_USAGE_STORAGE_BIT|VK_IMAGE_USAGE_SAMPLED_BIT|VK_IMAGE_USAGE_TRANSFER_DST_BIT|VK_IMAGE_USAGE_TRANSFER_SRC_BIT).sharingMode(VK_SHARING_MODE_EXCLUSIVE);
                var alternateFormats=imageVariants.entrySet().stream().filter(entry->entry.getKey().startsWith(name+"@")).map(Map.Entry::getValue).distinct().toList();
                if(!alternateFormats.isEmpty())info.flags(VK_IMAGE_CREATE_MUTABLE_FORMAT_BIT);
                info.extent().set(spec.width(),spec.height(),spec.depth());
                var pointer=stack.mallocLong(1);var alloc=stack.mallocPointer(1);
                check(Vma.vmaCreateImage(device.vma(),info,VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE),pointer,alloc,null),"Storage image "+name);
                handle=pointer.get(0);allocation=alloc.get(0);
                var viewInfo=VkImageViewCreateInfo.calloc(stack).sType$Default().image(handle).viewType(switch(spec.dimensions()){case 1->VK_IMAGE_VIEW_TYPE_1D;case 2->VK_IMAGE_VIEW_TYPE_2D;default->VK_IMAGE_VIEW_TYPE_3D;}).format(format);
                viewInfo.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
                check(vkCreateImageView(device.vkDevice(),viewInfo,null,pointer),"Storage view "+name);view=pointer.get(0);
                for(String alternate:alternateFormats){
                    com.mojang.renderpearl.api.GpuFormat alternateGpu;
                    try{alternateGpu=com.mojang.renderpearl.api.GpuFormat.valueOf(org.enyo.lumen.client.pack.LegacyDrawPrograms.format(alternate.toUpperCase(java.util.Locale.ROOT)));}
                    catch(java.io.IOException e){throw new IllegalArgumentException(e);}
                    if(alternateGpu.blockSize()!=com.mojang.renderpearl.api.GpuFormat.valueOf(spec.format()).blockSize())throw new IllegalArgumentException("Incompatible storage image view: "+name+" / "+alternate);
                    viewInfo.format(VulkanConst.toVk(alternateGpu));
                    check(vkCreateImageView(device.vkDevice(),viewInfo,null,pointer),"Storage image alias "+name+" / "+alternate);variants.put(alternate,pointer.get(0));
                }
                var transition=VkImageMemoryBarrier.calloc(1,stack).sType$Default().oldLayout(VK_IMAGE_LAYOUT_UNDEFINED).newLayout(VK_IMAGE_LAYOUT_GENERAL).srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).image(handle).dstAccessMask(VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT);
                transition.subresourceRange().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
                vkCmdPipelineBarrier(commands(),VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,null,null,transition);
                clear(commands(),stack);
            }catch(RuntimeException e){device.createCommandEncoder().queueForDestroy(this);throw e;}
        }
        void clear(VkCommandBuffer command,MemoryStack stack) {
            var range=VkImageSubresourceRange.calloc(1,stack).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
            vkCmdClearColorImage(command,handle,VK_IMAGE_LAYOUT_GENERAL,VkClearColorValue.calloc(stack),range);
        }
        public void destroy(){variants.values().forEach(value->vkDestroyImageView(device.vkDevice(),value,null));if(view!=0)vkDestroyImageView(device.vkDevice(),view,null);if(handle!=0)Vma.vmaDestroyImage(device.vma(),handle,allocation);}
    }
    private final class Program implements Destroyable {
        private static final int TEXTURE_SETS=16;
        long module,pipelineLayout,pipeline;
        int[] local,maxGroups;
        final String[] inputNames;
        final NativeShaderPack.Input[] inputs;
        final boolean shadowStage;
        final LinkedHashMap<List<Object>,TextureSet> textureSets=new LinkedHashMap<>(16,.75f,true);
        void retire(List<Object> key){var retired=textureSets.remove(key);if(retired!=null)retireTextureSet(retired);}
        void evict(){while(textureSets.size()>TEXTURE_SETS){var eldest=textureSets.entrySet().iterator();retireTextureSet(eldest.next().getValue());eldest.remove();}}
        void retireAll(){textureSets.values().forEach(ComputeGraph.this::retireTextureSet);textureSets.clear();}
        Program(String name,NativeShaderPack.Compute spec) {
            var owner=pack.passes().stream().filter(pass->pass.compute()==spec).findFirst().orElseThrow();
            inputNames=owner.inputs().keySet().toArray(String[]::new);
            inputs=owner.inputs().values().toArray(NativeShaderPack.Input[]::new);
            shadowStage=pack.shadow()!=null&&pack.passes().stream().anyMatch(pass->pass.compute()==spec&&pass.stage().equals("shadow"));
            var spirv=ShaderBinaryCache.runtime().compileCompute(name,StorageShader.decorate(spec.source(),pack,spec));
            try(var stack=MemoryStack.stackPush()) {
                var properties=VkPhysicalDeviceProperties.calloc(stack);vkGetPhysicalDeviceProperties(device.vkDevice().getPhysicalDevice(),properties);
                var limits=properties.limits();local=ComputeCompiler.localSize(spirv);maxGroups=new int[]{limits.maxComputeWorkGroupCount(0),limits.maxComputeWorkGroupCount(1),limits.maxComputeWorkGroupCount(2)};long invocations=1;
                for(int i=0;i<3;i++) {
                    if(local[i]<1||local[i]>limits.maxComputeWorkGroupSize(i)||spec.groups().get(i)>limits.maxComputeWorkGroupCount(i))throw new IllegalArgumentException("Compute dispatch exceeds GPU limits: "+name);
                    invocations*=local[i];
                }
                if(invocations>limits.maxComputeWorkGroupInvocations())throw new IllegalArgumentException("Compute local size exceeds GPU invocation limit: "+name);
                var pointer=stack.mallocLong(1);
                check(vkCreateShaderModule(device.vkDevice(),VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(spirv),null,pointer),"Compute shader module");module=pointer.get(0);
                var push=VkPushConstantRange.calloc(1,stack).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT).offset(0).size(16);
                check(vkCreatePipelineLayout(device.vkDevice(),VkPipelineLayoutCreateInfo.calloc(stack).sType$Default().pSetLayouts(stack.longs(computeUniformLayout,layout,computeSamplerLayout)).pPushConstantRanges(push),null,pointer),"Compute pipeline layout");pipelineLayout=pointer.get(0);
                var info=VkComputePipelineCreateInfo.calloc(1,stack).sType$Default().layout(pipelineLayout);
                info.stage().sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main"));
                check(vkCreateComputePipelines(device.vkDevice(),((NativePipelineCache)device).lumen$driverCache(),info,null,pointer),"Compute pipeline "+name);pipeline=pointer.get(0);
            }catch(RuntimeException e){device.createCommandEncoder().queueForDestroy(this);throw e;}finally{MemoryUtil.memFree(spirv);}
        }
        public void destroy(){if(pipeline!=0)vkDestroyPipeline(device.vkDevice(),pipeline,null);if(pipelineLayout!=0)vkDestroyPipelineLayout(device.vkDevice(),pipelineLayout,null);if(module!=0)vkDestroyShaderModule(device.vkDevice(),module,null);}
    }
    static int format(String name){return VulkanConst.toVk(com.mojang.renderpearl.api.GpuFormat.valueOf(name));}
    @Override public void close() {
        if(closed)return;closed=true;GRAPHICS.values().removeIf(value->value==this);
        StorageShader.releaseImageViews(pack);
        programs.values().forEach(Program::retireAll);
        programs.values().forEach(p->device.createCommandEncoder().queueForDestroy(p));images.values().forEach(i->device.createCommandEncoder().queueForDestroy(i));
        storageBuffers.values().forEach(com.mojang.renderpearl.api.buffers.GpuBuffer::close);
        images.values().forEach(i->{if(i.upload!=null)i.upload.close();});
        if(voxelUniform!=null)voxelUniform.close();
        if(emptyShadow!=null)emptyShadow.close();shadowUniform=null;
        var retiredMeshPools=List.copyOf(meshPools);meshPools.clear();meshBindings.clear();
        device.createCommandEncoder().queueForDestroy(()->{
            retiredMeshPools.forEach(owner->vkDestroyDescriptorPool(device.vkDevice(),owner.handle,null));
            if(pool!=0)vkDestroyDescriptorPool(device.vkDevice(),pool,null);
            if(sampler!=0)vkDestroySampler(device.vkDevice(),sampler,null);
            if(linearSampler!=0)vkDestroySampler(device.vkDevice(),linearSampler,null);
            if(layout!=0)vkDestroyDescriptorSetLayout(device.vkDevice(),layout,null);
            if(computeUniformLayout!=0)vkDestroyDescriptorSetLayout(device.vkDevice(),computeUniformLayout,null);
            if(computeSamplerLayout!=0)vkDestroyDescriptorSetLayout(device.vkDevice(),computeSamplerLayout,null);
            if(meshLayout!=0)vkDestroyDescriptorSetLayout(device.vkDevice(),meshLayout,null);
        });
    }
}
