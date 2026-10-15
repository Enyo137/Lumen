package org.enyo.lumen.client.pack;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Content-addressed translation cache; changed includes/options never reuse stale programs. */
final class LegacyProgramCache {
    private static final Gson JSON=new Gson();
    private final Path directory;
    private int writes;
    LegacyProgramCache(Path directory){this.directory=directory;}
    private static byte[] digest(byte[] bytes){try{return MessageDigest.getInstance("SHA-256").digest(bytes);}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
    LegacyShaderCompiler.Program translate(String name,String source,LegacyShaderCompiler.Stage stage)throws IOException{
        String key=HexFormat.of().formatHex(digest(("legacy-translation-v24\n"+stage+"\n"+source).getBytes(StandardCharsets.UTF_8)));
        Path file=directory.resolve(key+".program");
        try{
            long size=Files.size(file);if(size<34||size>8*1024*1024)throw new IOException("Invalid program cache size");
            byte[] bytes=Files.readAllBytes(file),payload=Arrays.copyOfRange(bytes,32,bytes.length);
            if(!MessageDigest.isEqual(Arrays.copyOf(bytes,32),digest(payload)))throw new IOException("Invalid program checksum");
            var program=JSON.fromJson(new String(payload,StandardCharsets.UTF_8),LegacyShaderCompiler.Program.class);
            if(program!=null)return program;
        }catch(IOException|RuntimeException ignored){}
        var program=LegacyShaderCompiler.translate(name,source,stage);
        byte[] payload=JSON.toJson(program).getBytes(StandardCharsets.UTF_8);
        if(payload.length<=8*1024*1024-32){
            Path temporary=null;
            try{
                Files.createDirectories(directory);temporary=Files.createTempFile(directory,"program-",".tmp");
                byte[] bytes=new byte[payload.length+32];System.arraycopy(digest(payload),0,bytes,0,32);System.arraycopy(payload,0,bytes,32,payload.length);Files.write(temporary,bytes);
                try{Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}
                if(writes++%64==0)try(var files=Files.list(directory)){
                    record Entry(Path path,long size,long modified) {}
                    var entries=new ArrayList<Entry>();long total=0;
                    for(var path:files.filter(path->path.toString().endsWith(".program")).toList()){
                        var attributes=Files.readAttributes(path,java.nio.file.attribute.BasicFileAttributes.class);
                        entries.add(new Entry(path,attributes.size(),attributes.lastModifiedTime().toMillis()));total+=attributes.size();
                    }
                    if(total>128L*1024*1024){
                        entries.sort(Comparator.comparingLong(Entry::modified));
                        for(var entry:entries){if(total<=128L*1024*1024)break;Files.deleteIfExists(entry.path());total-=entry.size();}
                    }
                }
            }catch(IOException ignored){}
            finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
        }
        return program;
    }
}
