package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativePbrPackTest {
    @TempDir Path directory;
    private ShaderPackRepository repository(String before,String after)throws IOException {
        var root=directory.resolve("PBR");
        try(var paths=Files.walk(Path.of("examples/Lumen-PBR"))){for(var source:paths.toList()){var dest=root.resolve(Path.of("examples/Lumen-PBR").relativize(source));if(Files.isDirectory(source))Files.createDirectories(dest);else Files.copy(source,dest);}}
        var manifest=root.resolve("lumen.json");Files.writeString(manifest,Files.readString(manifest).replace(before,after));
        return new ShaderPackRepository(directory);
    }
    @Test void materialGroupsUseExplicitIdsAndNamedPbrTextures()throws Exception {
        var pack=repository("unused","unused").load("PBR");
        assertEquals(101,pack.materials().entries().get("minecraft:block/quartz_block_top").id());
        assertEquals(101,pack.materials().entries().get("minecraft:block/quartz_block_side").id());
        assertEquals("normal",pack.materials().entries().get("minecraft:item/diamond_sword").normal());
        assertTrue(pack.materials().resourceTextures());
    }
    @Test void optionChangesDoNotRenumberMaterials()throws Exception {
        var repository=repository("unused","unused");
        assertEquals(repository.load("PBR").materials(),repository.load("PBR",Map.of("VIEW","3")).materials());
    }
    @Test void rejectsFractionalIds()throws Exception {var repository=repository("\"id\": 101","\"id\": 101.5");assertThrows(IOException.class,()->repository.load("PBR"));}
    @Test void rejectsReservedZeroId()throws Exception {var repository=repository("\"id\": 101","\"id\": 0");assertThrows(IOException.class,()->repository.load("PBR"));}
    @Test void rejectsIdsBeyondExact24BitEncoding()throws Exception {var repository=repository("\"id\": 101","\"id\": 16777216");assertThrows(IOException.class,()->repository.load("PBR"));}
    @Test void rejectsUnknownPbrAssets()throws Exception {var repository=repository("\"normal\": \"normal\"","\"normal\": \"absent\"");assertThrows(IOException.class,()->repository.load("PBR"));}
    @Test void rejectsUnnamespacedSelectors()throws Exception {var repository=repository("minecraft:block/quartz_block_top","block/quartz_block_top");assertThrows(IOException.class,()->repository.load("PBR"));}
}
