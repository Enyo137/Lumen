package org.enyo.lumen.client.pack;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
class LegacyProgramCacheTest {
    @TempDir Path directory;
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
