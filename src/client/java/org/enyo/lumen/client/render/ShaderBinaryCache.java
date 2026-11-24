package org.enyo.lumen.client.render;

import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.vulkan.glsl.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.lwjgl.system.MemoryUtil;

/**
 * Stores immutable, unlinked SPIR-V; every consumer gets its own rebindable module.
 * Like Iris, GLSL is compiled on a worker pool ahead of the render thread, which then
 * only links the finished modules. Identical sources compile once, even while in flight.
 */
public final class ShaderBinaryCache {
    private static ShaderBinaryCache runtime;
    public static ShaderBinaryCache runtime(){
        Path directory=net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("cache/lumen/spirv-mc26.2-v1");
        if(runtime==null||!runtime.directory.equals(directory))runtime=new ShaderBinaryCache(directory);
        return runtime;
    }
    // Half the cores, at most eight: compilation shares the CPU with chunk meshing and the game.
    private static final int WORKERS=Math.clamp(Math.min(8,(Runtime.getRuntime().availableProcessors()+1)/2),1,Runtime.getRuntime().availableProcessors());
    private static final ExecutorService COMPILERS=Executors.newFixedThreadPool(WORKERS,
        Thread.ofPlatform().daemon().priority(Thread.NORM_PRIORITY-1).name("Lumen shader compiler-",0).factory());
    // Each worker owns a compiler; shaderc compiler objects are not shared between threads.
    private static final ThreadLocal<GlslCompiler> GRAPHICS=ThreadLocal.withInitial(GlslCompiler::new);
    private final Path directory;
    private final Map<String,CompletableFuture<byte[]>> pending=new ConcurrentHashMap<>();
    private final AtomicInteger writes=new AtomicInteger();
    private final AtomicLong hits=new AtomicLong(),misses=new AtomicLong(),prewarmed=new AtomicLong();
    public ShaderBinaryCache(Path directory){this.directory=directory;}
    public long hits(){return hits.get();}
    public long misses(){return misses.get();}
    /** Shaders compiled on the worker pool rather than the render thread. */
    public long prewarmed(){return prewarmed.get();}
    public static int workers(){return WORKERS;}
    /** Runs CPU-only shader preparation (source translation) on the compile pool. */
    public static CompletableFuture<Void> submit(Runnable task){return CompletableFuture.runAsync(task,COMPILERS);}
    public static java.util.concurrent.Executor executor(){return COMPILERS;}
    /** Waits for background preparation; failures are left for the caller's own synchronous attempt to report. */
    public static void await(CompletableFuture<?> task){
        if(task==null)return;
        try{task.join();}catch(CompletionException|CancellationException ignored){}
    }
    private static String computeKey(String source){return HexFormat.of().formatHex(digest(("mc26.2-compute-vulkan1.2-v2\n"+source).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
    // Version the key alongside Minecraft's compiler flags/global defines.
    private static String graphicsKey(ShaderType type,String source){return HexFormat.of().formatHex(digest(("mc26.2-glsl-v1\n"+type+"\n"+source).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}

    /** Starts compiling a graphics stage exactly as {@link #compile} would; completes immediately when cached. */
    public CompletableFuture<?> prewarm(String name,String source,ShaderType type){
        String key=graphicsKey(type,source);Path file=directory.resolve(key+".spv");
        return schedule(key,file,()->{
            try(var module=GRAPHICS.get().createIntermediary(name,source,type)){return payload(module.spirv());}
            catch(ShaderCompileException e){throw new CompletionException(e);}
        });
    }
    public CompletableFuture<?> prewarmCompute(String name,String source){
        String key=computeKey(source);Path file=directory.resolve(key+".compute.spv");
        return schedule(key,file,()->{var bytes=ComputeCompiler.compile(name,source);try{return payload(bytes);}finally{MemoryUtil.memFree(bytes);}});
    }
    private CompletableFuture<?> schedule(String key,Path file,java.util.function.Supplier<byte[]> compile){
        var existing=pending.get(key);
        if(existing!=null)return existing;
        if(Files.isRegularFile(file))return CompletableFuture.completedFuture(null);
        return pending.computeIfAbsent(key,ignored->CompletableFuture.supplyAsync(()->{
            byte[] payload=compile.get();prewarmed.incrementAndGet();store(file,payload);return payload;
        },COMPILERS));
    }
    /** A finished background compile, or null so the caller compiles and reports any error itself. */
    private byte[] take(String key){
        var future=pending.remove(key);
        if(future==null)return null;
        try{return future.join();}catch(CompletionException|CancellationException failed){return null;}
    }

    public ByteBuffer compileCompute(String name,String source){
        String key=computeKey(source);
        Path file=directory.resolve(key+".compute.spv");
        byte[] payload=take(key);boolean fresh=payload!=null;
        if(payload==null)payload=read(file);
        if(payload!=null&&ByteBuffer.wrap(payload).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt()==0x07230203){
            (fresh?misses:hits).incrementAndGet();return MemoryUtil.memAlloc(payload.length).put(payload).flip();
        }
        misses.incrementAndGet();var bytes=ComputeCompiler.compile(name,source);
        if(bytes.remaining()<=8*1024*1024-32)store(file,payload(bytes));
        return bytes;
    }
    public IntermediaryShaderModule compile(GlslCompiler compiler,String name,String source,ShaderType type)throws ShaderCompileException{
        String key=graphicsKey(type,source);
        Path file=directory.resolve(key+".spv");
        byte[] payload=take(key);boolean fresh=payload!=null;
        if(payload==null)payload=read(file);
        if(payload!=null){
            ByteBuffer bytes=MemoryUtil.memAlloc(payload.length);bytes.put(payload).flip();
            try{
                var module=IntermediaryShaderModule.createFromSpirv(name,bytes);
                // Rehydrate the same interface adjustments as a fresh native compile.
                if(source.contains("#define LUMEN_STORAGE 1"))LumenStorageReflection.separate(module);
                if(type==ShaderType.FRAGMENT&&source.contains("#define LUMEN_NATIVE 1"))LumenOutputLocations.restore(module,source);
                (fresh?misses:hits).incrementAndGet();return module;
            }
            catch(ShaderCompileException|RuntimeException e){MemoryUtil.memFree(bytes);/* Recompile below. */}
        }
        misses.incrementAndGet();
        var module=compiler.createIntermediary(name,source,type);
        var original=module.spirv();
        if(original!=null&&original.remaining()<8*1024*1024-32)store(file,payload(original));
        return module;
    }
    private static byte[] payload(ByteBuffer spirv){byte[] payload=new byte[spirv.remaining()];spirv.duplicate().get(payload);return payload;}
    /** A missing, damaged or unwritable cache never prevents loading. */
    private byte[] read(Path file){
        try{
            long size=Files.size(file);
            if(size<52||size>8*1024*1024)return null;
            byte[] stored=Files.readAllBytes(file),payload=Arrays.copyOfRange(stored,32,stored.length);
            if(payload.length%4!=0||!MessageDigest.isEqual(Arrays.copyOf(stored,32),digest(payload)))return null;
            return payload;
        }catch(IOException ignored){return null;}
    }
    private void store(Path file,byte[] payload){
        if(payload.length>8*1024*1024-32)return;
        Path temporary=null;
        try{
            Files.createDirectories(directory);
            temporary=Files.createTempFile(directory,"shader-",".tmp");
            byte[] stored=new byte[payload.length+32];System.arraycopy(digest(payload),0,stored,0,32);System.arraycopy(payload,0,stored,32,payload.length);
            Files.write(temporary,stored);
            try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}
            if(writes.getAndIncrement()%64==0)trim();
        }catch(IOException ignored){}
        finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
    }
    private static byte[] digest(byte[] bytes){try{return MessageDigest.getInstance("SHA-256").digest(bytes);}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    private synchronized void trim()throws IOException{
        try(var files=Files.list(directory)){
            record Entry(Path path,long size,long modified){}
            var entries=new ArrayList<Entry>();long total=0;
            for(var file:files.filter(path->path.getFileName().toString().endsWith(".spv")).toList()){
                java.nio.file.attribute.BasicFileAttributes attributes;
                try{attributes=Files.readAttributes(file,java.nio.file.attribute.BasicFileAttributes.class);}catch(NoSuchFileException concurrentlyTrimmed){continue;}
                entries.add(new Entry(file,attributes.size(),attributes.lastModifiedTime().toMillis()));total+=attributes.size();
            }
            if(total>1024L*1024*1024){
                entries.sort(Comparator.comparingLong(Entry::modified));
                for(var entry:entries){if(total<=1024L*1024*1024)break;Files.deleteIfExists(entry.path());total-=entry.size();}
            }
        }
    }
}
