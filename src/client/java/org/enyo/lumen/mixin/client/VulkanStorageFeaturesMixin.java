package org.enyo.lumen.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.renderpearl.backend.vulkan.VulkanBackend;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Enables every supported shader capability that pack GLSL can request: storage and
 * blending features Lumen needs, plus the optional arithmetic, typeless storage-image
 * and small-type storage features Iris enables on Vulkan. Nothing unsupported is requested.
 */
@Mixin(VulkanBackend.class)
public abstract class VulkanStorageFeaturesMixin {
    @WrapOperation(method="createDevice(Lcom/mojang/renderpearl/backend/vulkan/init/FeatureSet;Lcom/mojang/renderpearl/backend/vulkan/VulkanPhysicalDevice;)Lorg/lwjgl/vulkan/VkDevice;",at=@At(value="INVOKE",target="Lorg/lwjgl/vulkan/VK12;vkCreateDevice(Lorg/lwjgl/vulkan/VkPhysicalDevice;Lorg/lwjgl/vulkan/VkDeviceCreateInfo;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Lorg/lwjgl/PointerBuffer;)I"))
    private static int lumen$storage(VkPhysicalDevice physical,VkDeviceCreateInfo info,VkAllocationCallbacks allocator,PointerBuffer pointer,Operation<Integer> original) {
        try(var stack=MemoryStack.stackPush()) {
            var vulkan11=VkPhysicalDeviceVulkan11Features.calloc(stack).sType$Default();
            var vulkan12=VkPhysicalDeviceVulkan12Features.calloc(stack).sType$Default().pNext(vulkan11.address());
            var supportedAll=VkPhysicalDeviceFeatures2.calloc(stack).sType$Default().pNext(vulkan12.address());
            VK12.vkGetPhysicalDeviceFeatures2(physical,supportedAll);
            var supported=supportedAll.features();
            var enabled=info.pEnabledFeatures();
            if(enabled!=null) {
                enabled.fragmentStoresAndAtomics(enabled.fragmentStoresAndAtomics()||supported.fragmentStoresAndAtomics());
                enabled.vertexPipelineStoresAndAtomics(enabled.vertexPipelineStoresAndAtomics()||supported.vertexPipelineStoresAndAtomics());
                enabled.shaderStorageImageExtendedFormats(enabled.shaderStorageImageExtendedFormats()||supported.shaderStorageImageExtendedFormats());
                enabled.shaderStorageImageReadWithoutFormat(enabled.shaderStorageImageReadWithoutFormat()||supported.shaderStorageImageReadWithoutFormat());
                enabled.shaderStorageImageWriteWithoutFormat(enabled.shaderStorageImageWriteWithoutFormat()||supported.shaderStorageImageWriteWithoutFormat());
                enabled.independentBlend(enabled.independentBlend()||supported.independentBlend());
                enabled.geometryShader(enabled.geometryShader()||supported.geometryShader());
                enabled.tessellationShader(enabled.tessellationShader()||supported.tessellationShader());
                enabled.shaderInt64(enabled.shaderInt64()||supported.shaderInt64());
                enabled.shaderInt16(enabled.shaderInt16()||supported.shaderInt16());
                enabled.shaderFloat64(enabled.shaderFloat64()||supported.shaderFloat64());
                enabled.shaderImageGatherExtended(enabled.shaderImageGatherExtended()||supported.shaderImageGatherExtended());
                enabled.shaderClipDistance(enabled.shaderClipDistance()||supported.shaderClipDistance());
                enabled.shaderCullDistance(enabled.shaderCullDistance()||supported.shaderCullDistance());
            }
            // Minecraft already chains the core 1.1/1.2 feature structs for its own requirements;
            // fill in their optional members rather than adding duplicate structs.
            for(var node=VkBaseOutStructure.createSafe(info.pNext());node!=null;node=node.pNext()) {
                int type=node.sType();long next=node.address();
                if(type==VK12.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_1_FEATURES) {
                    var target=VkPhysicalDeviceVulkan11Features.create(next);
                    target.storageBuffer16BitAccess(target.storageBuffer16BitAccess()||vulkan11.storageBuffer16BitAccess());
                    target.uniformAndStorageBuffer16BitAccess(target.uniformAndStorageBuffer16BitAccess()||vulkan11.uniformAndStorageBuffer16BitAccess());
                    target.storagePushConstant16(target.storagePushConstant16()||vulkan11.storagePushConstant16());
                    target.storageInputOutput16(target.storageInputOutput16()||vulkan11.storageInputOutput16());
                } else if(type==VK12.VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES) {
                    var target=VkPhysicalDeviceVulkan12Features.create(next);
                    target.shaderFloat16(target.shaderFloat16()||vulkan12.shaderFloat16());
                    target.shaderInt8(target.shaderInt8()||vulkan12.shaderInt8());
                    target.storageBuffer8BitAccess(target.storageBuffer8BitAccess()||vulkan12.storageBuffer8BitAccess());
                    target.uniformAndStorageBuffer8BitAccess(target.uniformAndStorageBuffer8BitAccess()||vulkan12.uniformAndStorageBuffer8BitAccess());
                    target.shaderSubgroupExtendedTypes(target.shaderSubgroupExtendedTypes()||vulkan12.shaderSubgroupExtendedTypes());
                    target.shaderBufferInt64Atomics(target.shaderBufferInt64Atomics()||vulkan12.shaderBufferInt64Atomics());
                    target.shaderSharedInt64Atomics(target.shaderSharedInt64Atomics()||vulkan12.shaderSharedInt64Atomics());
                    target.scalarBlockLayout(target.scalarBlockLayout()||vulkan12.scalarBlockLayout());
                }
            }
            // Packs use NV partitioned subgroups on NVIDIA (Alpha Piscium); SPIR-V needs the device extension.
            String partitioned=NVShaderSubgroupPartitioned.VK_NV_SHADER_SUBGROUP_PARTITIONED_EXTENSION_NAME;
            boolean partitionedSupported=lumen$deviceExtension(physical,partitioned,stack);
            if(partitionedSupported&&!lumen$requested(info,partitioned)) {
                var requested=info.ppEnabledExtensionNames();int count=requested==null?0:requested.remaining();
                // Minecraft reads the create info again after vkCreateDevice returns; the list lives with the device.
                var names=org.lwjgl.system.MemoryUtil.memAllocPointer(count+1);
                for(int i=0;i<count;i++)names.put(i,requested.get(requested.position()+i));
                names.put(count,org.lwjgl.system.MemoryUtil.memAddress(org.lwjgl.system.MemoryUtil.memUTF8(partitioned)));
                info.ppEnabledExtensionNames(names);
            }
            org.enyo.lumen.client.pack.StandardMacros.partitionedSubgroups=partitionedSupported;
            return original.call(physical,info,allocator,pointer);
        }
    }
    @org.spongepowered.asm.mixin.Unique
    private static boolean lumen$deviceExtension(VkPhysicalDevice physical,String name,MemoryStack stack) {
        var count=stack.mallocInt(1);
        VK12.vkEnumerateDeviceExtensionProperties(physical,(java.nio.ByteBuffer)null,count,null);
        // Drivers list hundreds of extensions; too many for the thread-local stack.
        var properties=VkExtensionProperties.malloc(count.get(0));
        try{
            VK12.vkEnumerateDeviceExtensionProperties(physical,(java.nio.ByteBuffer)null,count,properties);
            for(var property:properties)if(property.extensionNameString().equals(name))return true;
            return false;
        }finally{properties.free();}
    }
    @org.spongepowered.asm.mixin.Unique
    private static boolean lumen$requested(VkDeviceCreateInfo info,String name) {
        var names=info.ppEnabledExtensionNames();
        if(names!=null)for(int i=names.position();i<names.limit();i++)if(org.lwjgl.system.MemoryUtil.memUTF8(names.get(i)).equals(name))return true;
        return false;
    }
}