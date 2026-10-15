package org.enyo.lumen.client.render;

import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.lwjgl.system.MemoryUtil;

/** Stores immutable, unlinked SPIR-V; every consumer gets its own rebindable module. */
public final class ShaderBinaryCache {
    private static ShaderBinaryCache runtime;
    public static ShaderBinaryCache runtime(){
        Path directory=net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("cache/lumen/spirv-mc26.2-v1");
        if(runtime==null||!runtime.directory.equals(directory))runtime=new ShaderBinaryCache(directory);
        return runtime;
    }
    private final Path directory;
    private int writes;
    private long hits,misses;
    public ShaderBinaryCache(Path directory){this.directory=directory;}
    public long hits(){return hits;}
    public long misses(){return misses;}
    public ByteBuffer compileCompute(String name,String source){
        String key=HexFormat.of().formatHex(digest(("mc26.2-compute-vulkan1.2-v1\n"+source).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Path file=directory.resolve(key+".compute.spv");
        try{
            long size=Files.size(file);if(size<52||size>8*1024*1024)throw new IOException("Invalid compute cache size");
            byte[] stored=Files.readAllBytes(file),payload=Arrays.copyOfRange(stored,32,stored.length);
            if(payload.length%4!=0||!MessageDigest.isEqual(Arrays.copyOf(stored,32),digest(payload))||ByteBuffer.wrap(payload).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt()!=0x07230203)throw new IOException("Invalid compute cache");
            ByteBuffer bytes=MemoryUtil.memAlloc(payload.length);bytes.put(payload).flip();hits++;return bytes;
        }catch(IOException ignored){}
        misses++;var bytes=ComputeCompiler.compile(name,source);Path temporary=null;
        try{
            if(bytes.remaining()>8*1024*1024-32)return bytes;
            byte[] payload=new byte[bytes.remaining()];bytes.duplicate().get(payload);
            Files.createDirectories(directory);temporary=Files.createTempFile(directory,"compute-",".tmp");
            Files.write(temporary,ByteBuffer.allocate(payload.length+32).put(digest(payload)).put(payload).array());
            try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}
            if(writes++%64==0)trim();
        }catch(IOException ignored){}
        finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
        return bytes;
    }
    private static byte[] digest(byte[] bytes){try{return MessageDigest.getInstance("SHA-256").digest(bytes);}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    public IntermediaryShaderModule compile(GlslCompiler compiler,String name,String source,ShaderType type)throws ShaderCompileException{
        // Version the key alongside Minecraft's compiler flags/global defines.
        String key=HexFormat.of().formatHex(digest(("mc26.2-glsl-v1\n"+type+"\n"+source).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Path file=directory.resolve(key+".spv");
        try{
            long size=Files.size(file);
            if(size<52||size>8*1024*1024)throw new IOException("Invalid cached shader size");
            byte[] stored=Files.readAllBytes(file),payload=Arrays.copyOfRange(stored,32,stored.length);
            if(payload.length%4!=0||!MessageDigest.isEqual(Arrays.copyOf(stored,32),digest(payload)))throw new IOException("Invalid cached shader checksum");
            ByteBuffer bytes=MemoryUtil.memAlloc(payload.length);bytes.put(payload).flip();
            try{
                var module=IntermediaryShaderModule.createFromSpirv(name,bytes);
                // Rehydrate the same interface adjustments as a fresh native compile.
                if(source.contains("#define LUMEN_STORAGE 1"))LumenStorageReflection.separate(module);
                if(type==ShaderType.FRAGMENT&&source.contains("#define LUMEN_NATIVE 1"))LumenOutputLocations.restore(module,source);
                hits++;return module;
            }
            catch(ShaderCompileException|RuntimeException e){MemoryUtil.memFree(bytes);throw new IOException("Invalid cached shader",e);}
        }catch(IOException ignored){/* A missing, damaged or unwritable cache never prevents loading. */}
        misses++;
        var module=compiler.createIntermediary(name,source,type);
        var original=module.spirv();
        if(original!=null&&original.remaining()<8*1024*1024-32){
            byte[] payload=new byte[original.remaining()];original.duplicate().get(payload);
            Path temporary=null;
            try{
                Files.createDirectories(directory);
                temporary=Files.createTempFile(directory,"shader-",".tmp");
                byte[] stored=new byte[payload.length+32];System.arraycopy(digest(payload),0,stored,0,32);System.arraycopy(payload,0,stored,32,payload.length);
                Files.write(temporary,stored);
                try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException e){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}
                if(writes++%64==0)trim();
            }catch(IOException ignored){}
            finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
        }
        return module;
    }
    private void trim()throws IOException{
        try(var files=Files.list(directory)){
            record Entry(Path path,long size,long modified){}
            var entries=new ArrayList<Entry>();long total=0;
            for(var file:files.filter(path->path.getFileName().toString().endsWith(".spv")).toList()){
                var attributes=Files.readAttributes(file,java.nio.file.attribute.BasicFileAttributes.class);
                entries.add(new Entry(file,attributes.size(),attributes.lastModifiedTime().toMillis()));total+=attributes.size();
            }
            if(total>1024L*1024*1024){
                entries.sort(Comparator.comparingLong(Entry::modified));
                for(var entry:entries){if(total<=1024L*1024*1024)break;Files.deleteIfExists(entry.path());total-=entry.size();}
            }
        }
    }
}
