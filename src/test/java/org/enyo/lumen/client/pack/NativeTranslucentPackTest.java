package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativeTranslucentPackTest {
    @TempDir Path directory;
    private ShaderPackRepository repository(String before,String after)throws Exception {
        var root=directory.resolve("Water");
        try(var paths=Files.walk(Path.of("examples/Lumen-Water"))) {
            for(var path:paths.toList()) {var target=root.resolve(Path.of("examples/Lumen-Water").relativize(path));if(Files.isDirectory(path))Files.createDirectories(target);else Files.copy(path,target);}
        }
        var file=root.resolve("lumen.json");
        String compact=com.google.gson.JsonParser.parseString(Files.readString(file)).toString();
        if(!before.equals("unused"))assertTrue(compact.contains(before.replace(" ","")),"Fixture mutation did not match");
        Files.writeString(file,compact.replace(before.replace(" ",""),after.replace(" ","")));
        return new ShaderPackRepository(directory);
    }
    @Test void keepsOpaqueAccumulationAndSurfaceOutputsSeparate()throws Exception {
        var pack=repository("unused","unused").load("Water");
        assertEquals(3,pack.translucent().accumulation().outputs().size());
        assertEquals(3,pack.translucent().surface().outputs().size());
        assertEquals("revealage",pack.translucent().blends().get("revealage"));
        assertFalse(pack.translucent().sceneWrite());
        assertEquals("TranslucentDepth",pack.passes().getLast().inputs().get("SurfaceDepth").source());
        assertEquals(4,pack.translucent().surfaceLayers());
        assertNotNull(pack.translucent().accumulation().vertexSource());
    }
    @Test void rejectsWritingOpaqueMaterialBuffers()throws Exception {
        assertThrows(IOException.class,()->repository("\"outputs\": [\"accumulation\",\"revealage\",\"layers\"]","\"outputs\": [\"opaqueMaterial\",\"revealage\",\"layers\"]").load("Water"));
    }
    @Test void rejectsSharedSurfaceAndAccumulationAttachments()throws Exception {
        assertThrows(IOException.class,()->repository("\"surfacePosition\",\"surfaceNormal\",\"surfaceData\"","\"accumulation\",\"surfaceNormal\",\"surfaceData\"").load("Water"));
    }
    @Test void rejectsWrongRevealageClear()throws Exception {
        assertThrows(IOException.class,()->repository("\"clear\": [1,1,1,1]","\"clear\": [0,0,0,0]").load("Water"));
    }
    @Test void rejectsUnknownBlendMode()throws Exception {
        assertThrows(IOException.class,()->repository("\"accumulation\": \"add\"","\"accumulation\": \"mystery\"").load("Water"));
    }
    @Test void rejectsDuplicateTranslucentLayerConfiguration()throws Exception {
        assertThrows(IOException.class,()->repository("\"layers\": [\"solid\",\"cutout\"]","\"layers\": [\"solid\",\"cutout\",\"translucent\"]").load("Water"));
    }
    @Test void rejectsPersistentSurfaceTargets()throws Exception {
        assertThrows(IOException.class,()->repository("\"surfaceNormal\": {\"format\": \"RGBA16_FLOAT\"}","\"surfaceNormal\": {\"format\": \"RGBA16_FLOAT\", \"persistent\": true}").load("Water"));
    }
    @Test void rejectsTranslucentDepthWithoutSurfaceReplay()throws Exception {
        var root=directory.resolve("Water");repository("unused","unused");
        var file=root.resolve("lumen.json");var json=com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        json.getAsJsonObject("translucent").remove("surface");Files.writeString(file,json.toString());
        assertThrows(IOException.class,()->new ShaderPackRepository(directory).load("Water"));
    }
}
