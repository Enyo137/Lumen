package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.util.*;

/** Iris texture-stage overrides match both the authored sampler name and texture dimension. */
final class LegacyTextureInputs {
    private LegacyTextureInputs(){}
    static NativeShaderPack.Input empty(String type,Map<String,NativeShaderPack.Texture> textures)throws IOException{
        int dimensions=type.endsWith("1D")?1:type.endsWith("3D")?3:0;if(dimensions==0)throw new IOException("Unsupported unbound sampler: "+type);
        String format=type.startsWith("usampler")?"RGBA8_UINT":type.startsWith("isampler")?"RGBA8_SINT":"RGBA8_UNORM";
        return register("legacy_unbound_"+type,new NativeShaderPack.Texture(new byte[]{0,0,0,(byte)(format.endsWith("UNORM")?255:1)},false,false,new NativeShaderPack.RawTexture(format,1,1,1,dimensions)),textures);
    }
    static String override(LegacyPack pack,String program,String sampler,String type){
        String custom=pack.properties().get("customTexture."+sampler);
        if(custom!=null)return custom;
        String stage=program.startsWith("gbuffers_")||program.equals("shadow")?"gbuffers":program.equals("final")?"composite":program.replaceAll("\\d+$","");
        String authored=sampler.equals("lumen_legacyTexture")?"texture":sampler;
        for(String prefix:List.of("texture."+program+"."+authored,"texture."+stage+"."+authored,"texture."+authored)){
            String selected=null;
            for(var entry:pack.properties().entrySet())if(entry.getKey().equals(prefix)||entry.getKey().matches(java.util.regex.Pattern.quote(prefix)+"\\.\\d+")){
                String[] fields=entry.getValue().strip().split("\\s+");
                String target=fields.length==1?"2D":fields[1].replace("TEXTURE_","");
                if(type.endsWith(target)||type.equals("sampler2DShadow")&&target.equals("2D"))selected=entry.getValue();
            }
            if(selected!=null)return selected;
        }
        return sampler.equals("noisetex")?pack.properties().get("texture.noise"):null;
    }
    static NativeShaderPack.Input load(String id,String definition,ShaderPackRepository.SourceReader reader,Map<String,NativeShaderPack.Texture> textures)throws IOException{
        String[] fields=definition.strip().split("\\s+");String path=fields[0];
        if(fields.length==1&&path.contains(":"))return new NativeShaderPack.Input(switch(path){case "minecraft:textures/atlas/blocks_n.png"->"NormalAtlas";case "minecraft:textures/atlas/blocks_s.png"->"SpecularAtlas";case "minecraft:textures/atlas/blocks.png"->"BlockAtlas";default->"resource:"+path;},true);
        if(path.startsWith("/"))path=path.substring(1);ShaderPackRepository.validatePath(path);
        if(fields.length==1){if(!path.endsWith(".png"))throw new IOException("Expected PNG texture or raw texture specification: "+definition);return register(id,new NativeShaderPack.Texture(reader.read(path),true,true),textures);}
        int dimensions=switch(fields[1]){case "TEXTURE_1D"->1;case "TEXTURE_2D"->2;case "TEXTURE_3D"->3;default->throw new IOException("Unsupported texture target: "+fields[1]);};
        if(fields.length!=dimensions+5)throw new IOException("Invalid raw texture specification: "+definition);
        int[] size={1,1,1};try{for(int i=0;i<dimensions;i++){size[i]=Integer.parseInt(fields[3+i]);if(size[i]<=0)throw new NumberFormatException();}}catch(NumberFormatException e){throw new IOException("Invalid raw texture dimensions: "+definition,e);}
        String format=LegacyDrawPrograms.format(fields[2]);String pixelFormat=fields[3+dimensions],pixelType=fields[4+dimensions];
        int sourceChannels=switch(pixelFormat){case "RED","RED_INTEGER"->1;case "RG","RG_INTEGER"->2;case "RGB","RGB_INTEGER"->3;case "RGBA","RGBA_INTEGER"->4;default->throw new IOException("Unsupported raw pixel format: "+pixelFormat);};
        int componentBytes=switch(pixelType){case "UNSIGNED_BYTE","BYTE"->1;case "HALF_FLOAT","UNSIGNED_SHORT","SHORT"->2;case "FLOAT","UNSIGNED_INT","INT"->4;default->throw new IOException("Unsupported raw pixel type: "+pixelType);};
        String componentSuffix=switch(pixelType){case "UNSIGNED_BYTE","UNSIGNED_SHORT"->pixelFormat.endsWith("INTEGER")?"UINT":"UNORM";case "BYTE","SHORT"->pixelFormat.endsWith("INTEGER")?"SINT":"SNORM";case "HALF_FLOAT","FLOAT"->"FLOAT";case "UNSIGNED_INT"->"UINT";default->"SINT";};
        int targetChannels=format.startsWith("RGBA")?4:format.startsWith("RG")?2:1;
        if(!format.endsWith(componentSuffix)||com.mojang.renderpearl.api.GpuFormat.valueOf(format).blockSize()!=targetChannels*componentBytes)throw new IOException("Raw pixel conversion is not implemented: "+pixelType+" to "+format);
        byte[] source=reader.read(path),data;
        try{
            int pixels=Math.multiplyExact(Math.multiplyExact(size[0],size[1]),size[2]);
            if(source.length!=Math.multiplyExact(pixels,sourceChannels*componentBytes))throw new IOException("Raw texture byte count differs from dimensions: "+path);
            data=new byte[Math.multiplyExact(pixels,targetChannels*componentBytes)];
            int alpha=componentSuffix.equals("FLOAT")?(componentBytes==2?0x3c00:Float.floatToRawIntBits(1)):componentSuffix.endsWith("NORM")?(componentSuffix.equals("SNORM")?(1<<(componentBytes*8-1))-1:(1<<(componentBytes*8))-1):1;
            for(int pixel=0;pixel<pixels;pixel++){
                System.arraycopy(source,pixel*sourceChannels*componentBytes,data,pixel*targetChannels*componentBytes,Math.min(sourceChannels,targetChannels)*componentBytes);
                if(targetChannels==4&&sourceChannels<4)for(int b=0;b<componentBytes;b++)data[(pixel*4+3)*componentBytes+b]=(byte)(alpha>>>(b*8));
            }
        }catch(ArithmeticException e){throw new IOException("Raw texture dimensions overflow: "+path,e);}
        return register(id,new NativeShaderPack.Texture(data,!format.endsWith("UINT")&&!format.endsWith("SINT"),true,new NativeShaderPack.RawTexture(format,size[0],size[1],size[2],dimensions)),textures);
    }
    private static NativeShaderPack.Input register(String id,NativeShaderPack.Texture texture,Map<String,NativeShaderPack.Texture> textures){
        for(var entry:textures.entrySet()){
            var existing=entry.getValue();
            if(existing.linear()==texture.linear()&&existing.repeat()==texture.repeat()&&Objects.equals(existing.raw(),texture.raw())&&Arrays.equals(existing.png(),texture.png()))return new NativeShaderPack.Input("texture:"+entry.getKey(),texture.linear());
        }
        textures.put(id,texture);return new NativeShaderPack.Input("texture:"+id,texture.linear());
    }
}
