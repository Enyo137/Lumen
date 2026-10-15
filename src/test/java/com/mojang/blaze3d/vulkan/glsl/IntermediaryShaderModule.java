package com.mojang.blaze3d.vulkan.glsl;

import com.mojang.renderpearl.util.ShaderCompileException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.spvc.Spvc;
import org.lwjgl.util.spvc.SpvcReflectedResource;

/**
 * Test shim replacing the unlinked shader module Minecraft 26.3 removed. Compiles through Lumen's
 * own GLSL compiler and reflects with SPIRV-Cross, so the compilation tests keep their shape.
 */
public final class IntermediaryShaderModule implements AutoCloseable {
    private final ByteBuffer spirv;
    private final List<SpvVariable> inputs=new ArrayList<>(),outputs=new ArrayList<>();
    private final List<SpvSampler> samplers=new ArrayList<>();
    private final List<SpvUniformBuffer> uniformBuffers=new ArrayList<>();
    IntermediaryShaderModule(ByteBuffer spirv)throws ShaderCompileException{
        this.spirv=spirv;
        try(var stack=MemoryStack.stackPush()){
            var pointer=stack.callocPointer(1);check(Spvc.spvc_context_create(pointer));long context=pointer.get(0);
            try{
                check(Spvc.spvc_context_parse_spirv(context,spirv.asIntBuffer(),spirv.remaining()/4,pointer));long ir=pointer.get(0);
                check(Spvc.spvc_context_create_compiler(context,0,ir,1,pointer));long compiler=pointer.get(0);
                check(Spvc.spvc_compiler_create_shader_resources(compiler,pointer));long resources=pointer.get(0);
                var count=stack.callocPointer(1);var offset=stack.callocInt(1);
                for(int type:new int[]{3,4}){
                    check(Spvc.spvc_resources_get_resource_list_for_type(resources,type,pointer,count));
                    for(var resource:SpvcReflectedResource.create(pointer.get(0),(int)count.get(0))){
                        Spvc.spvc_compiler_get_binary_offset_for_decoration(compiler,resource.id(),30,offset);
                        (type==3?inputs:outputs).add(new SpvVariable(resource.nameString(),offset.get(0)));
                    }
                }
                check(Spvc.spvc_resources_get_resource_list_for_type(resources,7,pointer,count));
                for(var resource:SpvcReflectedResource.create(pointer.get(0),(int)count.get(0))){
                    long type=Spvc.spvc_compiler_get_type_handle(compiler,resource.type_id());
                    samplers.add(new SpvSampler(resource.nameString(),Spvc.spvc_type_get_image_dimension(type)));
                }
                check(Spvc.spvc_resources_get_resource_list_for_type(resources,1,pointer,count));
                for(var resource:SpvcReflectedResource.create(pointer.get(0),(int)count.get(0))){
                    String block=Spvc.spvc_compiler_get_name(compiler,resource.base_type_id());
                    uniformBuffers.add(new SpvUniformBuffer(block==null||block.isEmpty()?resource.nameString():block));
                }
            }finally{Spvc.spvc_context_destroy(context);}
        }
    }
    private static void check(int result)throws ShaderCompileException{if(result!=0)throw new ShaderCompileException("Reflection failed: "+result);}
    public ByteBuffer spirv(){return spirv;}
    public List<SpvVariable> inputs(){return inputs;}
    public List<SpvVariable> outputs(){return outputs;}
    public List<SpvSampler> samplers(){return samplers;}
    public List<SpvUniformBuffer> uniformBuffers(){return uniformBuffers;}
    @Override public void close(){MemoryUtil.memFree(spirv);}
}
