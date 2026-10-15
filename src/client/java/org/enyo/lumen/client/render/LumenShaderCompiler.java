package org.enyo.lumen.client.render;

import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.util.ShaderCompileException;
import java.nio.ByteBuffer;
import java.util.Map;
import net.minecraft.client.renderer.ShaderDefines;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.shaderc.Shaderc;
import org.lwjgl.util.shaderc.ShadercIncludeResolve;
import org.lwjgl.util.shaderc.ShadercIncludeResultRelease;

/**
 * GLSL to SPIR-V for Lumen's graphics stages. Matches Minecraft 26.3's compiler options (Vulkan 1.2,
 * automatic bindings, debug names for reflection, defines as macros, namespaced includes) and adds
 * automatic interface locations: pack code rarely declares them, and Lumen links stages by name.
 */
public final class LumenShaderCompiler {
    private LumenShaderCompiler(){}
    // shaderc compilers are not shared between threads; each worker and the render thread owns one.
    private static final ThreadLocal<Long> COMPILER=ThreadLocal.withInitial(()->{
        long compiler=Shaderc.shaderc_compiler_initialize();
        if(compiler==0)throw new IllegalStateException("Could not initialize shaderc");
        return compiler;
    });
    private static final ShadercIncludeResultRelease RELEASE=ShadercIncludeResultRelease.create((user,result)->new ShaderSource.CachedIncludeSource(result).close());

    public static ByteBuffer compile(String name,String source,Stage stage,ShaderDefines defines,Map<String,String> includes)throws ShaderCompileException{
        long options=Shaderc.shaderc_compile_options_initialize();
        if(stage==Stage.VERTEX)source=TerrainLightMask.apply(source);
        var text=MemoryUtil.memUTF8(source,false);var file=MemoryUtil.memUTF8(name);var entry=MemoryUtil.memUTF8("main");
        var resolve=ShadercIncludeResolve.create((user,requested,type,requesting,depth)->{
            String include=MemoryUtil.memUTF8(requested);String content=LumenIncludes.resolve(includes,include);
            return content==null?ShaderSource.CachedIncludeSource.createError("not found: "+include).includeResultPtr()
                :ShaderSource.CachedIncludeSource.create(net.minecraft.resources.Identifier.parse(include),content).includeResultPtr();
        });
        long result=0;
        try{
            Shaderc.shaderc_compile_options_set_target_env(options,Shaderc.shaderc_target_env_vulkan,Shaderc.shaderc_env_version_vulkan_1_2);
            Shaderc.shaderc_compile_options_set_auto_bind_uniforms(options,true);
            Shaderc.shaderc_compile_options_set_auto_map_locations(options,true);
            Shaderc.shaderc_compile_options_set_preserve_bindings(options,false);
            Shaderc.shaderc_compile_options_set_generate_debug_info(options);
            Shaderc.shaderc_compile_options_set_optimization_level(options,Shaderc.shaderc_optimization_level_zero);
            Shaderc.shaderc_compile_options_add_macro_definition(options,"RENDERPEARL_DEPTH_IS_ZERO_TO_ONE","");
            // Minecraft 26.2 defined these for every shader; original packs still use the GL names.
            Shaderc.shaderc_compile_options_add_macro_definition(options,"gl_VertexID","gl_VertexIndex");
            Shaderc.shaderc_compile_options_add_macro_definition(options,"gl_InstanceID","gl_InstanceIndex");
            defines.values().forEach((key,value)->Shaderc.shaderc_compile_options_add_macro_definition(options,key,value));
            defines.flags().forEach(flag->Shaderc.shaderc_compile_options_add_macro_definition(options,flag,""));
            Shaderc.shaderc_compile_options_set_include_callbacks(options,resolve,RELEASE,0L);
            result=Shaderc.shaderc_compile_into_spv(COMPILER.get(),text,stage.shadercKind,file,entry,options);
            if(result==0)throw new ShaderCompileException("shaderc returned no result for "+name);
            if(Shaderc.shaderc_result_get_compilation_status(result)!=Shaderc.shaderc_compilation_status_success)
                throw new ShaderCompileException("Couldn't parse GLSL: "+Shaderc.shaderc_result_get_error_message(result));
            var bytes=Shaderc.shaderc_result_get_bytes(result);
            return MemoryUtil.memAlloc(bytes.remaining()).put(bytes).flip();
        }finally{
            if(result!=0)Shaderc.shaderc_result_release(result);
            Shaderc.shaderc_compile_options_release(options);resolve.free();
            MemoryUtil.memFree(text);MemoryUtil.memFree(file);MemoryUtil.memFree(entry);
        }
    }
}
