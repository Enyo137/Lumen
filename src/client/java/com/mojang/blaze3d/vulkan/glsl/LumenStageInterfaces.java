package com.mojang.blaze3d.vulkan.glsl;

import java.util.*;
import org.enyo.lumen.client.pack.LegacyShaderCompiler.Stage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.spvc.*;

/** Assigns locations across stages, including per-vertex arrays and interface blocks. */
public final class LumenStageInterfaces {
    private record Variable(String key,int offset,int width,String signature) { }
    private LumenStageInterfaces() { }
    public static void link(List<IntermediaryShaderModule> chain,List<Stage> extras)throws ShaderCompileException{
        var stages=new ArrayList<Stage>();stages.add(Stage.VERTEX);stages.addAll(extras);stages.add(Stage.FRAGMENT);
        for(int i=0;i<chain.size()-1;i++){
            var producer=chain.get(i);var consumer=chain.get(i+1);
            var outputs=reflect(producer,false,stages.get(i));var inputs=reflect(consumer,true,stages.get(i+1));
            var byName=new HashMap<String,Variable>();var locations=new HashMap<String,Integer>();int next=0;
            for(var output:outputs){byName.put(output.key(),output);locations.put(output.key(),next);producer.spirv().asIntBuffer().put(output.offset(),next);next+=output.width();}
            for(var input:inputs){
                var output=byName.get(input.key());
                if(output==null)throw new ShaderCompileException(stages.get(i+1)+" input is not provided by "+stages.get(i)+": "+input.key());
                if(!output.signature().equals(input.signature()))throw new ShaderCompileException("Stage interface type mismatch: "+input.key()+" ("+output.signature()+" / "+input.signature()+")");
                consumer.spirv().asIntBuffer().put(input.offset(),locations.get(input.key()));
            }
        }
    }
    /**
     * The vertex module's output locations as they are now, to put back once its Vulkan module is built.
     * Vertex modules come from VulkanDevice's shader cache and are shared by every pipeline using them;
     * vanilla's rebind never resets vertex outputs, so a link must not leak into the next pipeline.
     */
    public static Runnable keepVertexOutputs(IntermediaryShaderModule vertex)throws ShaderCompileException{
        var outputs=reflect(vertex,false,Stage.VERTEX);var data=vertex.spirv().asIntBuffer();
        int[] offsets=new int[outputs.size()],values=new int[outputs.size()];
        for(int i=0;i<offsets.length;i++){offsets[i]=outputs.get(i).offset();values[i]=data.get(offsets[i]);}
        return()->{var target=vertex.spirv().asIntBuffer();for(int i=0;i<offsets.length;i++)target.put(offsets[i],values[i]);};
    }
    private static List<Variable> reflect(IntermediaryShaderModule module,boolean input,Stage stage)throws ShaderCompileException{
        try(var stack=MemoryStack.stackPush()){
            var pointer=stack.callocPointer(1);check(Spvc.spvc_context_create(pointer));long context=pointer.get(0);
            try{
                check(Spvc.spvc_context_parse_spirv(context,module.spirv().asIntBuffer(),module.spirv().remaining()/4,pointer));long ir=pointer.get(0);
                check(Spvc.spvc_context_create_compiler(context,0,ir,1,pointer));long compiler=pointer.get(0);
                check(Spvc.spvc_compiler_create_shader_resources(compiler,pointer));long resources=pointer.get(0);
                var count=stack.callocPointer(1);check(Spvc.spvc_resources_get_resource_list_for_type(resources,input?3:4,pointer,count));
                var variables=SpvcReflectedResource.create(pointer.get(0),(int)count.get(0));var result=new ArrayList<Variable>();
                var offset=stack.callocInt(1);
                for(var resource:variables){
                    long type=Spvc.spvc_compiler_get_type_handle(compiler,resource.type_id());
                    boolean patch=Spvc.spvc_compiler_has_decoration(compiler,resource.id(),15);
                    boolean perVertex=!patch&&(input&&(stage==Stage.GEOMETRY||stage==Stage.TESS_CONTROL||stage==Stage.TESS_EVALUATION)||!input&&stage==Stage.TESS_CONTROL);
                    String key=resource.nameString();
                    if(Set.of("lumen_legacyEntityOverlay_input","lumen_waterMaskSurface_input").contains(key))key=key.substring(0,key.length()-6);
                    if(Spvc.spvc_type_get_num_member_types(type)>0){String block=Spvc.spvc_compiler_get_name(compiler,resource.base_type_id());if(block!=null&&!block.isEmpty())key=block;}
                    if(patch)key="patch:"+key;
                    if(!Spvc.spvc_compiler_get_binary_offset_for_decoration(compiler,resource.id(),30,offset))throw new ShaderCompileException("Stage varying needs a location: "+key);
                    var shape=shape(compiler,type,perVertex);
                    result.add(new Variable(key,offset.get(0),shape.width(),shape.signature()));
                }
                return result;
            }finally{Spvc.spvc_context_destroy(context);}
        }
    }
    private record Shape(int width,String signature) { }
    private static Shape shape(long compiler,long type,boolean stripOuter)throws ShaderCompileException{
        int members=Spvc.spvc_type_get_num_member_types(type),width=0;String signature;
        if(members>0){
            var body=new StringBuilder("{");for(int i=0;i<members;i++){
                var member=shape(compiler,Spvc.spvc_compiler_get_type_handle(compiler,Spvc.spvc_type_get_member_type(type,i)),false);
                width+=member.width();body.append(member.signature()).append(';');
            }signature=body.append('}').toString();
        }else{
            int columns=Math.max(1,Spvc.spvc_type_get_columns(type)),vector=Math.max(1,Spvc.spvc_type_get_vector_size(type));
            width=columns*((vector*Spvc.spvc_type_get_bit_width(type)+127)/128);
            signature=Spvc.spvc_type_get_basetype(type)+":"+Spvc.spvc_type_get_bit_width(type)+":"+vector+":"+columns;
        }
        int dimensions=Spvc.spvc_type_get_num_array_dimensions(type);
        // SPIRV-Cross lists the outermost array dimension last.
        for(int i=0;i<dimensions-(stripOuter?1:0);i++){
            int size=Spvc.spvc_type_get_array_dimension(type,i);if(size<=0)throw new ShaderCompileException("Unsized varying array");
            width=Math.multiplyExact(width,size);signature+="["+size+"]";
        }
        return new Shape(width,signature);
    }
    private static void check(int result)throws ShaderCompileException{if(result!=0)throw new ShaderCompileException("Unable to reflect stage interface: "+result);}
}
