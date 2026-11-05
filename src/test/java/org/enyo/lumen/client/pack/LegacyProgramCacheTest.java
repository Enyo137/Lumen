package org.enyo.lumen.client.pack;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class LegacyProgramCacheTest {
    @TempDir Path directory;
    @Test void concurrentTranslationsAgreeAndFailedWorkCanBeRetried()throws Exception{
        var cache=new LegacyProgramCache(directory);
        String source="#version 130\nuniform float value;void main(){gl_FragColor=vec4(value);}";
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(4)){
            var futures=new java.util.ArrayList<java.util.concurrent.Future<LegacyShaderCompiler.Program>>();
            for(int i=0;i<16;i++)futures.add(pool.submit(()->cache.translate("test.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT)));
            var expected=futures.getFirst().get();for(var future:futures)assertEquals(expected,future.get());
            assertEquals(expected,new LegacyProgramCache(directory).translate("test.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT));
        }
        String tooLarge="x".repeat(8*1024*1024+1);
        for(int i=0;i<2;i++)assertThrows(java.io.IOException.class,()->cache.translate("bad.fsh",tooLarge,LegacyShaderCompiler.Stage.FRAGMENT));
        assertNotNull(cache.translate("bad.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT));
    }
    @Test void translationsSurviveRestartAndChangedSourcesAndDamagedFilesAreRebuilt()throws Exception{
        String source="#version 130\n/* DRAWBUFFERS:01 */\nuniform float gain;void main(){gl_FragData[0]=vec4(gain);gl_FragData[1]=vec4(1);}";
        var first=new LegacyProgramCache(directory).translate("test.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT);
        var restarted=new LegacyProgramCache(directory);
        assertEquals(first,restarted.translate("test.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT));
        var changed=restarted.translate("test.fsh",source.replace("vec4(1)","vec4(2)"),LegacyShaderCompiler.Stage.FRAGMENT);
        assertNotEquals(first.source(),changed.source());
        try(var files=Files.list(directory)){for(var file:files.toList())Files.writeString(file,"broken");}
        assertEquals(first,restarted.translate("test.fsh",source,LegacyShaderCompiler.Stage.FRAGMENT));
    }
}
