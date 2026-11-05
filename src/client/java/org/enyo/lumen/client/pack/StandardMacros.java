package org.enyo.lumen.client.pack;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;

/**
 * Iris's standard environment macros, detected from the running game and Vulkan device as
 * Iris 26.3 does instead of being fixed at build time. Extension macros differ deliberately:
 * Iris defines every glslang extension on Vulkan, while Lumen defines only those the device
 * can execute, so packs never select half-float, int64 or subgroup paths the GPU lacks.
 */
public final class StandardMacros {
    private StandardMacros() { }
    /** Used without a Vulkan device (tests, early menus): syntax-only extensions core in GLSL 4.50. */
    private static final List<String> CORE_EXTENSIONS=List.of(
        "GL_ARB_compute_shader","GL_ARB_conservative_depth","GL_ARB_derivative_control","GL_ARB_draw_instanced",
        "GL_ARB_enhanced_layouts","GL_ARB_explicit_attrib_location","GL_ARB_explicit_uniform_location",
        "GL_ARB_fragment_coord_conventions","GL_ARB_gpu_shader5","GL_ARB_separate_shader_objects",
        "GL_ARB_shader_bit_encoding","GL_ARB_shader_draw_parameters","GL_ARB_shader_image_load_store",
        "GL_ARB_shader_image_size","GL_ARB_shader_storage_buffer_object","GL_ARB_shader_texture_image_samples",
        "GL_ARB_shader_texture_lod","GL_ARB_shading_language_420pack","GL_ARB_shading_language_packing",
        "GL_ARB_texture_cube_map_array","GL_ARB_texture_gather","GL_ARB_texture_multisample",
        "GL_ARB_texture_query_lod","GL_ARB_uniform_buffer_object","GL_EXT_control_flow_attributes",
        "GL_EXT_samplerless_texture_functions","GL_GOOGLE_cpp_style_line_directive","GL_GOOGLE_include_directive");
    private static volatile String detected;
    private static volatile List<String> detectedExtensions;

    /** Macro block placed after {@code #version}; stable for the device's lifetime. */
    public static String header() {
        String cached=detected;
        if(cached!=null)return cached;
        var device=RenderSystem.tryGetDevice();
        var text=new StringBuilder();
        text.append("#define IS_IRIS 1\n#define IRIS_VERSION 11104\n");
        text.append("#define MC_VERSION ").append(minecraftVersion()).append('\n');
        text.append("#define MC_GL_VERSION 460\n#define MC_GLSL_VERSION 450\n");
        text.append("#define ").append(os()).append(" 1\n");
        String vendor="",name="";
        if(device!=null){var info=device.getDeviceInfo();vendor=info.vendorName();name=info.name();}
        text.append("#define ").append(vendor(vendor)).append(" 1\n");
        text.append("#define ").append(renderer(name)).append(" 1\n");
        for(String extension:extensions())text.append("#define MC_").append(extension).append(" 1\n");
        // Without a device the detection is provisional; detect again once Vulkan is running.
        if(device!=null)detected=text.toString();
        return text.toString();
    }
    /** Set at device creation when Lumen enabled VK_NV_shader_subgroup_partitioned. */
    public static volatile boolean partitionedSubgroups;
    /** Extensions whose {@code #extension} directives survive preprocessing; the same set as the macros. */
    public static List<String> extensions() {
        var cached=detectedExtensions;
        if(cached!=null)return cached;
        var device=RenderSystem.tryGetDevice();
        if(device==null||!(((org.enyo.lumen.mixin.client.GpuDeviceAccessor)device).lumen$getBackend() instanceof com.mojang.renderpearl.backend.vulkan.VulkanDevice vulkan))return CORE_EXTENSIONS;
        var result=new ArrayList<>(CORE_EXTENSIONS);
        try(var stack=MemoryStack.stackPush()){
            var physical=vulkan.vkDevice().getPhysicalDevice();
            var v11=VkPhysicalDeviceVulkan11Features.calloc(stack).sType$Default();
            var v12=VkPhysicalDeviceVulkan12Features.calloc(stack).sType$Default().pNext(v11.address());
            var all=VkPhysicalDeviceFeatures2.calloc(stack).sType$Default().pNext(v12.address());
            VK12.vkGetPhysicalDeviceFeatures2(physical,all);var v10=all.features();
            var subgroup=VkPhysicalDeviceSubgroupProperties.calloc(stack).sType$Default();
            VK12.vkGetPhysicalDeviceProperties2(physical,VkPhysicalDeviceProperties2.calloc(stack).sType$Default().pNext(subgroup.address()));
            // Features below are enabled whenever supported (VulkanStorageFeaturesMixin).
            if(v10.tessellationShader())result.add("GL_ARB_tessellation_shader");
            if(v10.shaderFloat64())result.add("GL_ARB_gpu_shader_fp64");
            if(v10.shaderInt64())result.add("GL_ARB_gpu_shader_int64");
            if(v10.shaderStorageImageReadWithoutFormat())result.add("GL_EXT_shader_image_load_formatted");
            if(v12.scalarBlockLayout())result.add("GL_EXT_scalar_block_layout");
            if(v12.shaderFloat16()){result.add("GL_EXT_shader_explicit_arithmetic_types_float16");result.add("GL_AMD_gpu_shader_half_float");}
            if(v10.shaderInt16()){result.add("GL_EXT_shader_explicit_arithmetic_types_int16");result.add("GL_AMD_gpu_shader_int16");}
            if(v12.shaderInt8())result.add("GL_EXT_shader_explicit_arithmetic_types_int8");
            if(v10.shaderInt64())result.add("GL_EXT_shader_explicit_arithmetic_types_int64");
            if(v11.storageBuffer16BitAccess())result.add("GL_EXT_shader_16bit_storage");
            if(v12.storageBuffer8BitAccess())result.add("GL_EXT_shader_8bit_storage");
            if(v12.shaderBufferInt64Atomics())result.add("GL_EXT_shader_atomic_int64");
            if(v12.shaderFloat16()&&v10.shaderInt64()&&device.getDeviceInfo().vendorName().equals("NVIDIA"))result.add("GL_NV_gpu_shader5");
            int stages=VK12.VK_SHADER_STAGE_FRAGMENT_BIT|VK12.VK_SHADER_STAGE_COMPUTE_BIT,operations=subgroup.supportedOperations();
            if((subgroup.supportedStages()&stages)==stages){
                String[] names={"basic","vote","arithmetic","ballot","shuffle","shuffle_relative","clustered","quad"};
                for(int bit=0;bit<names.length;bit++)if((operations&(1<<bit))!=0)result.add("GL_KHR_shader_subgroup_"+names[bit]);
                if((operations&VK12.VK_SUBGROUP_FEATURE_VOTE_BIT)!=0)result.add("GL_ARB_shader_group_vote");
                if((operations&VK12.VK_SUBGROUP_FEATURE_BALLOT_BIT)!=0&&v10.shaderInt64())result.add("GL_ARB_shader_ballot");
                if(partitionedSubgroups&&(operations&NVShaderSubgroupPartitioned.VK_SUBGROUP_FEATURE_PARTITIONED_BIT_NV)!=0)result.add("GL_NV_shader_subgroup_partitioned");
            }
        }
        detectedExtensions=List.copyOf(result);
        return detectedExtensions;
    }
    /** Iris's encoding: 26.3 becomes 260300 and 1.21.11 becomes 12111. */
    static String minecraftVersion() {
        String version;
        try{version=net.minecraft.DetectedVersion.tryDetectVersion().name();}catch(RuntimeException|LinkageError unavailable){version="26.3";}
        String[] parts=version.split("[.\\s-]");
        if(parts.length<2||!parts[0].matches("\\d+")||!parts[1].matches("\\d+"))return "260300";
        String bugfix=parts.length>2&&parts[2].matches("\\d+")?parts[2]:"0";
        return parts[0]+(parts[1].length()==1?"0":"")+parts[1]+(bugfix.length()==1?"0":"")+bugfix;
    }
    static String os() {
        String name=System.getProperty("os.name","").toLowerCase(Locale.ROOT);
        // Iris uses a distinct macro on macOS Vulkan: OpenGL-specific Mac workarounds do not apply to MoltenVK.
        return name.startsWith("windows")?"MC_OS_WINDOWS":name.startsWith("mac")||name.contains("darwin")?"MC_OS_MAC_VK":name.contains("linux")||name.contains("nux")?"MC_OS_LINUX":"MC_OS_UNKNOWN";
    }
    static String vendor(String vendor) {
        vendor=vendor.toLowerCase(Locale.ROOT);
        return vendor.startsWith("nvidia")?"MC_GL_VENDOR_NVIDIA":vendor.startsWith("amd")?"MC_GL_VENDOR_AMD":vendor.startsWith("intel")?"MC_GL_VENDOR_INTEL":vendor.startsWith("ati")?"MC_GL_VENDOR_ATI":"MC_GL_VENDOR_OTHER";
    }
    /** Matched on the device name: Vulkan's driver string starts with a version number, so Iris's driver-string match never fires. */
    static String renderer(String device) {
        device=device.toLowerCase(Locale.ROOT);
        if(device.contains("quadro")||device.matches(".*\\brtx a\\d.*")||device.contains("rtx pro"))return "MC_GL_RENDERER_QUADRO";
        if(device.contains("geforce")||device.contains("nvidia"))return "MC_GL_RENDERER_GEFORCE";
        if(device.contains("radeon")||device.startsWith("amd")||device.startsWith("ati"))return "MC_GL_RENDERER_RADEON";
        if(device.contains("intel"))return "MC_GL_RENDERER_INTEL";
        if(device.startsWith("apple"))return "MC_GL_RENDERER_APPLE";
        if(device.contains("llvmpipe")||device.contains("lavapipe")||device.contains("gallium"))return "MC_GL_RENDERER_GALLIUM";
        if(device.contains("mesa"))return "MC_GL_RENDERER_MESA";
        return "MC_GL_RENDERER_OTHER";
    }
}
