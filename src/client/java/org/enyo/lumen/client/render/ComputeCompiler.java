package org.enyo.lumen.client.render;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;

/** Compute uses shaderc directly; Minecraft's graphics compiler has no compute shader type. */
public final class ComputeCompiler {
    private ComputeCompiler() { }
    /** One reusable compiler per thread (worker pool or render thread); shaderc compilers are not shared across threads. */
    private record Instance(long compiler, long options) {
        static Instance create() {
            long compiler=Shaderc.shaderc_compiler_initialize(), options=Shaderc.shaderc_compile_options_initialize();
            if(compiler==0||options==0)throw new IllegalStateException("Could not initialize shaderc");
            Shaderc.shaderc_compile_options_set_target_env(options,Shaderc.shaderc_target_env_vulkan,Shaderc.shaderc_env_version_vulkan_1_2);
            // Like Iris, hand drivers optimized compute SPIR-V; descriptors use explicit bindings, so no reflection names are needed.
            Shaderc.shaderc_compile_options_set_optimization_level(options,Shaderc.shaderc_optimization_level_performance);
            return new Instance(compiler,options);
        }
    }
    private static final ThreadLocal<Instance> INSTANCE=ThreadLocal.withInitial(Instance::create);
    public static ByteBuffer compile(String name, String source) {
        var instance=INSTANCE.get();long result=0;
        var text=MemoryUtil.memUTF8(source,false);var file=MemoryUtil.memUTF8(name);var entry=MemoryUtil.memUTF8("main");
        try {
            result=Shaderc.shaderc_compile_into_spv(instance.compiler(),text,Shaderc.shaderc_compute_shader,file,entry,instance.options());
            if (result==0) throw new IllegalStateException("shaderc returned no result for " + name);
            if (Shaderc.shaderc_result_get_compilation_status(result)!=Shaderc.shaderc_compilation_status_success&&Boolean.getBoolean("lumen.backgroundTest"))
                try{java.nio.file.Files.createDirectories(java.nio.file.Path.of(".work"));java.nio.file.Files.writeString(java.nio.file.Path.of(".work/failed-compute-"+name.replaceAll("[^A-Za-z0-9_.-]","_")+".glsl"),source);}catch(java.io.IOException ignored){}
            if (Shaderc.shaderc_result_get_compilation_status(result)!=Shaderc.shaderc_compilation_status_success)
                throw new IllegalArgumentException("Compute shader " + name + ": " + Shaderc.shaderc_result_get_error_message(result));
            var bytes=Shaderc.shaderc_result_get_bytes(result);
            var copy=MemoryUtil.memAlloc(bytes.remaining()); copy.put(bytes).flip(); return copy;
        } finally {
            if(result!=0)Shaderc.shaderc_result_release(result);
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
