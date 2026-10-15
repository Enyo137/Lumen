package org.enyo.lumen.client.render;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;

/** Compute uses shaderc directly; Minecraft's graphics compiler has no compute shader type. */
public final class ComputeCompiler {
    private ComputeCompiler() { }
    public static ByteBuffer compile(String name, String source) {
        long compiler=Shaderc.shaderc_compiler_initialize(), options=Shaderc.shaderc_compile_options_initialize(), result=0;
        var text=MemoryUtil.memUTF8(source,false);var file=MemoryUtil.memUTF8(name);var entry=MemoryUtil.memUTF8("main");
        try {
            Shaderc.shaderc_compile_options_set_target_env(options,Shaderc.shaderc_target_env_vulkan,Shaderc.shaderc_env_version_vulkan_1_2);
            result=Shaderc.shaderc_compile_into_spv(compiler,text,Shaderc.shaderc_compute_shader,file,entry,options);
            if (Shaderc.shaderc_result_get_compilation_status(result)!=Shaderc.shaderc_compilation_status_success)
                throw new IllegalArgumentException("Compute shader " + name + ": " + Shaderc.shaderc_result_get_error_message(result));
            var bytes=Shaderc.shaderc_result_get_bytes(result);
            var copy=MemoryUtil.memAlloc(bytes.remaining()); copy.put(bytes).flip(); return copy;
        } finally {
            if(result!=0)Shaderc.shaderc_result_release(result);
            Shaderc.shaderc_compile_options_release(options); Shaderc.shaderc_compiler_release(compiler);
            MemoryUtil.memFree(text);MemoryUtil.memFree(file);MemoryUtil.memFree(entry);
        }
    }
    public static int[] localSize(ByteBuffer spirv) {
        var words=spirv.asIntBuffer();
        for(int i=5;i<words.limit();) {
            int size=words.get(i)>>>16, op=words.get(i)&65535;
            if(size==0)throw new IllegalArgumentException("Invalid SPIR-V instruction");
            if(op==16 && size>=6 && words.get(i+2)==17)return new int[]{words.get(i+3),words.get(i+4),words.get(i+5)};
            i+=size;
        }
        throw new IllegalArgumentException("Compute shader needs literal local_size_x/y/z (specialization constants are unsupported).");
    }
}
