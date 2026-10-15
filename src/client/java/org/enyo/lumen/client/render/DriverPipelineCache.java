package org.enyo.lumen.client.render;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import java.nio.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import org.lwjgl.system.*;
import org.lwjgl.vulkan.*;
import static org.lwjgl.vulkan.VK12.*;

/** Device-local driver binaries. Only disk IO runs off the render thread. */
public final class DriverPipelineCache implements AutoCloseable {
    private static final int LIMIT=256*1024*1024;
    private static final ExecutorService WRITER=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"Lumen pipeline cache writer");t.setDaemon(true);return t;});
    private final VulkanDevice device;
    private final Path file;
    private final byte[] identity;
    private long handle;
    private Future<?> lastWrite;
    public DriverPipelineCache(VulkanDevice device){
        this.device=device;
        try(var stack=MemoryStack.stackPush()){
            var properties=VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(device.vkDevice().getPhysicalDevice(),properties);
            var key=ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).putInt(properties.vendorID()).putInt(properties.deviceID()).putInt(properties.driverVersion());
            byte[] uuid=new byte[16];properties.pipelineCacheUUID().get(uuid);key.put(uuid);identity=key.array();
            file=net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("cache/lumen/driver-mc26.3-v1/"+HexFormat.of().formatHex(identity)+".bin");
            byte[] initial=null;
            try{long length=Files.size(file);if(length>=92&&length<=LIMIT+60)initial=decode(Files.readAllBytes(file),identity);}catch(java.io.IOException ignored){}
            var info=VkPipelineCacheCreateInfo.calloc(stack).sType$Default();
            ByteBuffer data=initial==null?null:MemoryUtil.memAlloc(initial.length).put(initial).flip();
            try{
                if(data!=null)info.pInitialData(data);
                var output=stack.mallocLong(1);
                int result=vkCreatePipelineCache(device.vkDevice(),info,null,output);
                if(result!=VK_SUCCESS&&data!=null){info.pInitialData(null);result=vkCreatePipelineCache(device.vkDevice(),info,null,output);initial=null;}
                if(result==VK_SUCCESS)handle=output.get(0);
                org.enyo.lumen.client.LumenClient.LOGGER.info("Lumen driver pipeline cache: {}",handle==0?"unavailable":initial==null?"cold":"loaded "+initial.length+" bytes");
            }finally{if(data!=null)MemoryUtil.memFree(data);}
        }
    }
    public long handle(){return handle;}
    public void save(){
        if(handle==0)return;
        try(var stack=MemoryStack.stackPush()){
            var size=stack.mallocPointer(1);
            if(vkGetPipelineCacheData(device.vkDevice(),handle,size,null)!=VK_SUCCESS||size.get(0)<32||size.get(0)>LIMIT)return;
            var data=MemoryUtil.memAlloc((int)size.get(0));
            try{
                if(vkGetPipelineCacheData(device.vkDevice(),handle,size,data)!=VK_SUCCESS)return;
                int length=(int)size.get(0);
                byte[] stored=new byte[60+length];data.get(stored,60,length);
                System.arraycopy(identity,0,stored,0,28);
                System.arraycopy(digest(stored,60,length),0,stored,28,32);
                lastWrite=WRITER.submit(()->write(stored));
            }finally{MemoryUtil.memFree(data);}
        }
    }
    private void write(byte[] stored){
        Path temporary=null;
        try{
            Files.createDirectories(file.getParent());temporary=Files.createTempFile(file.getParent(),"pipeline-",".tmp");Files.write(temporary,stored);
            try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}
        }catch(java.io.IOException ignored){}
        finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(java.io.IOException ignored){}}
    }
    public static byte[] encode(byte[] payload,byte[] identity){return ByteBuffer.allocate(60+payload.length).put(identity).put(digest(payload)).put(payload).array();}
    public static byte[] decode(byte[] stored,byte[] identity){
        if(identity.length!=28||stored.length<92||stored.length>LIMIT+60||!Arrays.equals(identity,Arrays.copyOf(stored,28)))return null;
        byte[] payload=Arrays.copyOfRange(stored,60,stored.length);
        if(!MessageDigest.isEqual(Arrays.copyOfRange(stored,28,60),digest(payload)))return null;
        var header=ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        if(header.getInt(0)<32||header.getInt(0)>payload.length||header.getInt(4)!=VK_PIPELINE_CACHE_HEADER_VERSION_ONE)return null;
        if(!Arrays.equals(Arrays.copyOfRange(identity,0,8),Arrays.copyOfRange(payload,8,16))||!Arrays.equals(Arrays.copyOfRange(identity,12,28),Arrays.copyOfRange(payload,16,32)))return null;
        return payload;
    }
    private static byte[] digest(byte[] bytes){return digest(bytes,0,bytes.length);}
    private static byte[] digest(byte[] bytes,int offset,int length){try{var hash=MessageDigest.getInstance("SHA-256");hash.update(bytes,offset,length);return hash.digest();}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    @Override public void close(){
        if(handle==0)return;
        save();vkDestroyPipelineCache(device.vkDevice(),handle,null);handle=0;
        // Device shutdown is the last chance to finish the daemon writer's snapshot.
        if(lastWrite!=null)try{lastWrite.get(2,TimeUnit.SECONDS);}
        catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(ExecutionException|TimeoutException ignored){}
    }
}
