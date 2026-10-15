package org.enyo.lumen.client.pack;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Resolves properties with the same option macros as the selected shader programs. */
public final class LegacyResources {
    private LegacyResources(){}
    public static Map<Integer,Long> buffers(NativeShaderPack pack){
        return buffers(pack,1,1);
    }
    public static Map<Integer,Long> buffers(NativeShaderPack pack,int width,int height){
        var result=new TreeMap<Integer,Long>();bufferDefinitions(pack).forEach((binding,spec)->result.put(binding,spec.resolve(width,height)));return result;
    }
    public static Map<Integer,NativeShaderPack.StorageBuffer> bufferDefinitions(NativeShaderPack pack){
        if(!pack.buffers().isEmpty()||pack.legacy()==null)return pack.buffers();
        try{return bufferDefinitions(pack.legacy().properties(),null);}catch(IOException e){throw new IllegalArgumentException(e);}
    }
    static Map<Integer,NativeShaderPack.StorageBuffer> bufferDefinitions(Map<String,String> properties,ShaderPackRepository.SourceReader reader)throws IOException{
        var result=new TreeMap<Integer,NativeShaderPack.StorageBuffer>();
        for(var entry:properties.entrySet())if(entry.getKey().startsWith("bufferObject.")){
            int binding=Integer.parseInt(entry.getKey().substring(13));if(binding<0||binding>15)throw new IOException("Invalid buffer binding: "+binding);
            var fields=entry.getValue().strip().split("\\s+");long bytes=Long.parseLong(fields[0]);float x=0,y=0;byte[] initial=null;
            if(fields.length==4){if(flag(fields[1],entry.getKey())){x=Float.parseFloat(fields[2]);y=Float.parseFloat(fields[3]);if(x<=0||y<=0)throw new IOException("Invalid relative buffer scales");}}
            else if(fields.length==2){if(reader==null)throw new IOException("Buffer initialization requires the pack's source snapshot");String path=fields[1].replaceFirst("^/","");ShaderPackRepository.validatePath(path);initial=reader.read(path);}
            else if(fields.length!=1)throw new IOException("Invalid buffer object: "+entry.getKey());
            result.put(binding,new NativeShaderPack.StorageBuffer(bytes,x,y,initial));
        }return result;
    }
    static NativeShaderPack.Input noise(LegacyPack pack,Map<String,NativeShaderPack.Texture> textures)throws IOException{
        String id="legacy_default_noise";
        if(!textures.containsKey(id)){
            int size=256;for(var program:pack.programs().values()){String value=program.directives().get("noiseTextureResolution");if(value!=null)size=Integer.parseInt(value);}
            if(size<=0||size>8192)throw new IOException("Invalid noise texture resolution: "+size);
            byte[] rgb=new byte[Math.multiplyExact(Math.multiplyExact(size,size),3)];new Random(0).nextBytes(rgb);
            var image=new java.awt.image.BufferedImage(size,size,java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for(int y=0;y<size;y++)for(int x=0;x<size;x++){int index=(y*size+x)*3;image.setRGB(x,y,0xff000000|Byte.toUnsignedInt(rgb[index])<<16|Byte.toUnsignedInt(rgb[index+1])<<8|Byte.toUnsignedInt(rgb[index+2]));}
            var bytes=new ByteArrayOutputStream();if(!javax.imageio.ImageIO.write(image,"png",bytes))throw new IOException("PNG encoder unavailable");
            textures.put(id,new NativeShaderPack.Texture(bytes.toByteArray(),true,true));
        }
        return new NativeShaderPack.Input("texture:"+id,true);
    }
    static Map<String,String> properties(ShaderPackRepository.SourceReader reader,Map<String,String> options,String dimension)throws IOException{
        return properties(reader,options,dimension,"shaders.properties");
    }
    static Map<String,String> properties(ShaderPackRepository.SourceReader reader,Map<String,String> options,String dimension,String path)throws IOException{
        return properties(reader,options,dimension,path,"");
    }
    static Map<String,String> properties(ShaderPackRepository.SourceReader reader,Map<String,String> options,String dimension,String path,String shaderMacros)throws IOException{
        if(!reader.exists(path))return Map.of();
        String common=reader.exists("lib/common.glsl")?LegacyShaderCompiler.expand(reader,"lib/common.glsl",options,new ArrayDeque<>()):"";
        boolean dedicatedCommon=!common.isEmpty();
        if(common.isEmpty())common=shaderMacros;
        var source=new StringBuilder("#version 450\n#define IS_IRIS 1\n#define IRIS_VERSION 11104\n#define MC_GL_VENDOR_OTHER 1\n#define MC_VERSION 260200\n#define MC_GL_VERSION 460\n#define MC_OS_WINDOWS 1\n#define MC_NORMAL_MAP 1\n#define MC_SPECULAR_MAP 1\n");
        source.append("#define ").append(switch(dimension){case "minecraft:the_nether"->"NETHER";case "minecraft:the_end"->"END";default->"OVERWORLD";}).append("\n");
        source.append(org.enyo.lumen.client.compat.DistantHorizonsCompat.macros());
        if(!dedicatedCommon)options.forEach((name,value)->{if(!value.equals("0"))source.append("#define ").append(name).append(' ').append(value).append('\n');});
        if(!common.isEmpty())source.append(common.replaceAll("(?m)^\\h*#version[^\\r\\n]*","")).append('\n');
        var logical=new StringBuilder();boolean continuation=false;
        for(String physical:reader.text(path).split("\\R",-1)){
            if(continuation&&physical.stripLeading().matches("#\\s*(?:if|ifdef|ifndef|elif|else|endif|define|undef)\\b.*")){logical.append('\n');continuation=false;}
            String line=continuation?physical.stripLeading():physical;int slashes=0;
            for(int i=line.length()-1;i>=0&&line.charAt(i)=='\\';i--)slashes++;
            continuation=(slashes&1)!=0;logical.append(continuation?line.substring(0,line.length()-1):line);
            if(!continuation)logical.append('\n');
        }
        var lines=logical.toString().split("\\R",-1);
        var conditionNames=new LinkedHashMap<String,Integer>();
        for(int i=0;i<lines.length;i++){
            String line=lines[i].stripLeading();
            if(line.matches("#\\s*(?:if|ifdef|ifndef|elif|else|endif|define|undef)\\b.*"))source.append(lines[i]).append('\n');
            else if(!line.startsWith("#")&&!line.startsWith("!")){
                source.append("const int lumen_property_").append(i).append("=0;\n");
                if((line.startsWith("image.")||line.startsWith("customTexture.")||line.startsWith("texture.")||line.startsWith("bufferObject.")||line.startsWith("uniform.")||line.startsWith("variable.")||line.startsWith("size.buffer."))&&line.contains("="))source.append("lumen_imageValue_").append(i).append(' ').append(line.substring(line.indexOf('=')+1)).append('\n');
            }
            if(line.matches("program\\.[^=]+\\.enabled\\s*=.*")){
                var identifiers=Pattern.compile("\\b[A-Za-z_]\\w*\\b").matcher(line.substring(line.indexOf('=')+1));
                while(identifiers.find()){String name=identifiers.group();if(!Set.of("true","false").contains(name))conditionNames.putIfAbsent(name,conditionNames.size());}
            }
        }
        conditionNames.forEach((name,index)->source.append("#ifdef ").append(name).append("\nconst int lumen_defined_").append(index).append("=1;\n#else\nconst int lumen_defined_").append(index).append("=0;\n#endif\n"));
        String processed=LegacyShaderCompiler.preprocess(path,source.toString(),LegacyShaderCompiler.Stage.FRAGMENT);
        var active=new BitSet(lines.length);var marker=Pattern.compile("lumen_property_(\\d+)\\s*=").matcher(processed);
        while(marker.find())active.set(Integer.parseInt(marker.group(1)));
        var selected=new StringBuilder();for(int i=0;i<lines.length;i++)if(active.get(i))selected.append(lines[i]).append('\n');
        var result=new TreeMap<String,String>();var properties=new Properties();properties.load(new StringReader(selected.toString()));
        properties.forEach((name,value)->result.put(name.toString(),value.toString()));
        var imageValues=Pattern.compile("(?m)^\\h*lumen_imageValue_(\\d+)\\h+([^\\r\\n]+)").matcher(processed);
        while(imageValues.find()){String line=lines[Integer.parseInt(imageValues.group(1))].strip();result.put(line.substring(0,line.indexOf('=')).strip(),imageValues.group(2).strip());}
        var flags=new HashMap<String,Double>();conditionNames.forEach((name,index)->{var defined=Pattern.compile("lumen_defined_"+index+"\\s*=\\s*([01])").matcher(processed);if(defined.find())flags.put(name,Double.parseDouble(defined.group(1)));});
        for(var entry:new ArrayList<>(result.entrySet()))if(entry.getKey().startsWith("program.")&&entry.getKey().endsWith(".enabled")){
            try{var expression=new LegacyExpressions(Map.of("uniform.bool.enabled",entry.getValue()));double enabled=expression.evaluate(name->{String value=options.get(name);if(value!=null)return Double.parseDouble(value);var flag=flags.get(name);if(flag==null)throw new IllegalArgumentException("Unknown program condition: "+name);return flag;},0,true).get("enabled");result.put(entry.getKey(),enabled==0?"false":"true");}
            catch(IllegalArgumentException e){throw new IOException(entry.getKey()+": "+e.getMessage(),e);}
        }
        return result;
    }
    public static Map<String,String> samplers(Map<String,String> properties)throws IOException{
        var result=new TreeMap<String,String>();for(var entry:properties.entrySet())if(entry.getKey().startsWith("image.")){
            var fields=entry.getValue().strip().split("\\s+");if(fields.length<7||fields.length>9)throw new IOException("Expected one to three image dimensions: "+entry.getKey());
            if(fields[0].equals("none"))continue;
            String previous=result.put(fields[0],entry.getKey().substring(6));if(previous!=null)throw new IOException("Duplicate image sampler: "+fields[0]);
        }return result;
    }
    static Map<String,NativeShaderPack.StorageImage> images(Map<String,String> properties,Map<String,LegacyShaderCompiler.Program> programs)throws IOException{
        var result=new TreeMap<String,NativeShaderPack.StorageImage>();
        for(var entry:properties.entrySet())if(entry.getKey().startsWith("image.")){
            String name=entry.getKey().substring(6);if(!name.matches("[A-Za-z_][A-Za-z0-9_]*"))throw new IOException("Invalid image name: "+name);
            var fields=entry.getValue().strip().split("\\s+");if(fields.length<7||fields.length>9)throw new IOException("Expected one to three image dimensions: "+entry.getKey());
            String format=LegacyDrawPrograms.format(fields[2].toUpperCase(Locale.ROOT));
            boolean clear=flag(fields[4],entry.getKey()),relative=flag(fields[5],entry.getKey());
            int[] size={1,1,1};float sx=0,sy=0;int dimensions=fields.length-6;
            try{if(relative){if(dimensions!=2)throw new NumberFormatException();sx=Float.parseFloat(fields[6]);sy=Float.parseFloat(fields[7]);if(!Float.isFinite(sx)||!Float.isFinite(sy)||sx<=0||sy<=0)throw new NumberFormatException();}
                else for(int i=0;i<dimensions;i++){size[i]=Integer.parseInt(fields[6+i]);if(size[i]<=0)throw new NumberFormatException();}}catch(NumberFormatException e){throw new IOException("Invalid image dimensions: "+name,e);}
            var writes=Pattern.compile("\\bimage(?:Store|Atomic\\w+)\\s*\\(\\s*"+Pattern.quote(name)+"\\b");
            boolean geometryWrites=programs.entrySet().stream().anyMatch(program->!program.getKey().endsWith(".csh")&&writes.matcher(program.getValue().source()).find());
            result.put(name,new NativeShaderPack.StorageImage(format,size[0],size[1],size[2],!clear,clear,geometryWrites,!format.endsWith("UINT"),dimensions,sx,sy));
        }samplers(properties);return result;
    }
    private static boolean flag(String value,String name)throws IOException{if(!value.equals("true")&&!value.equals("false"))throw new IOException("Invalid image flag: "+name);return Boolean.parseBoolean(value);}
    public static String decorate(String source,NativeShaderPack pack)throws IOException{
        if(pack.legacy()==null)return source;
        var buffers=buffers(pack);var indices=new ArrayList<>(buffers.keySet());
        var blocks=Pattern.compile("layout\\s*+\\(([^)]*+)\\)\\s*+((?:(?:readonly|writeonly|coherent|volatile|restrict)\\s++)*+buffer\\s++\\w++\\s*+\\{)").matcher(source);
        var remapped=new StringBuffer();while(blocks.find()){
            if(blocks.group(1).matches("(?s).*\\bset\\s*=\\s*[12]\\b.*")){blocks.appendReplacement(remapped,java.util.regex.Matcher.quoteReplacement(blocks.group()));continue;}
            var binding=Pattern.compile("\\bbinding\\s*=\\s*(\\d+)").matcher(blocks.group(1));
            if(!binding.find())throw new IOException("Original buffer block needs an explicit binding");
            int original=Integer.parseInt(binding.group(1)),index=indices.indexOf(original);if(index<0)throw new IOException("Missing bufferObject."+original);
            blocks.appendReplacement(remapped,java.util.regex.Matcher.quoteReplacement("layout(std430,set=1,binding="+(pack.images().size()*2+1+index)+") "+blocks.group(2)));
        }blocks.appendTail(remapped);source=remapped.toString();
        var samplers=samplers(pack.legacy().properties());
        var declarations=Pattern.compile("\\b((?:layout\\s*+\\([^)]*+\\)\\s*+)?(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s++)*+uniform\\s++(?:(?:readonly|writeonly|coherent|volatile|restrict)\\s++)*+([ui]?(?:image|sampler)[123]D)\\s++)([^;{}]++);").matcher(source);
        var normalized=new StringBuffer();while(declarations.find()){
            var replacement=new StringBuilder();for(String declaration:declarations.group(3).split(",")){
                String name=declaration.strip();
                boolean mappedImage=declarations.group(2).contains("image")&&pack.images().containsKey(name)&&!name.startsWith("lumen_");
                boolean mappedSampler=declarations.group(2).contains("sampler")&&samplers.containsKey(name);
                if(!mappedImage&&!mappedSampler)replacement.append(declarations.group(1)).append(name).append(';');
            }
            declarations.appendReplacement(normalized,java.util.regex.Matcher.quoteReplacement(replacement.toString()));
        }declarations.appendTail(normalized);source=normalized.toString();
        var header=new StringBuilder();
        // Map.copyOf iteration is randomized between JVM launches. Stable generated
        // source lets the content-addressed shader cache survive a client restart.
        for(String name:new TreeSet<>(pack.images().keySet()))if(!name.startsWith("lumen_")){
            header.append("#define ").append(name).append(" LumenImage_").append(name).append('\n');
        }
        for(var entry:samplers.entrySet()){
            header.append("#define ").append(entry.getKey()).append(" LumenVolume_").append(entry.getValue()).append('\n');
        }
        int newline=source.indexOf('\n');return source.substring(0,newline+1)+header+source.substring(newline+1);
    }
}
