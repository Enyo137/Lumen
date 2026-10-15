package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativeComputePackTest {
    @TempDir Path directory;
    private ShaderPackRepository repository(String before,String after)throws Exception {
        var root=directory.resolve("Voxels");
        try(var paths=Files.walk(Path.of("examples/Lumen-Voxels"))) {
            for(var path:paths.toList()) {var target=root.resolve(Path.of("examples/Lumen-Voxels").relativize(path));if(Files.isDirectory(path))Files.createDirectories(target);else Files.copy(path,target);}
        }
        var file=root.resolve("lumen.json");Files.writeString(file,Files.readString(file).replace(before,after));
        return new ShaderPackRepository(directory);
    }
    @Test void loadsOrderedComputeAndGeometryStorage()throws Exception {
        var pack=repository("unused","unused").load("Voxels");
        assertEquals("R8_UINT",pack.images().get("voxel").format());
        assertEquals(32,pack.images().get("lightA").depth());
        assertTrue(pack.images().get("voxel").geometryWrites());
        assertTrue(pack.passes().getFirst().compute().beforeWorld());
        assertEquals(16,pack.passes().get(2).compute().iterations());
        assertTrue(pack.passes().get(2).compute().reads().contains("lightB"));
        assertNull(pack.passes().get(3).compute());
    }
    @Test void rejectsUnknownStorageFormat()throws Exception {
        assertThrows(IOException.class,()->repository("R8_UINT","D32_FLOAT").load("Voxels"));
    }
    @Test void rejectsLinearIntegerSampling()throws Exception {
        assertThrows(IOException.class,()->repository("\"format\": \"R8_UINT\"","\"format\": \"R8_UINT\", \"linear\": true").load("Voxels"));
    }
    @Test void rejectsUnknownImages()throws Exception {
        assertThrows(IOException.class,()->repository("\"writes\": [\"voxel\"]","\"writes\": [\"missing\"]").load("Voxels"));
    }
    @Test void rejectsFractionalGroups()throws Exception {
        assertThrows(IOException.class,()->repository("[4,2,4]","[4,2.5,4]").load("Voxels"));
    }
    @Test void rejectsZeroDispatch()throws Exception {
        assertThrows(IOException.class,()->repository("[4,2,4]","[4,0,4]").load("Voxels"));
    }
    @Test void rejectsUnboundedIterations()throws Exception {
        assertThrows(IOException.class,()->repository("\"iterations\": 16","\"iterations\": 65").load("Voxels"));
    }
    @Test void rejectsVolumeMemoryOverflow()throws Exception {
        assertThrows(IOException.class,()->repository("\"width\": 32, \"height\": 16, \"depth\": 32","\"width\": 2048, \"height\": 2048, \"depth\": 2048").load("Voxels"));
    }
    @Test void acceptsSolasMaximumVolumeDimensions()throws Exception {
        var pack=repository("\"width\": 32, \"height\": 16, \"depth\": 32","\"width\": 512, \"height\": 256, \"depth\": 512").load("Voxels");
        assertEquals(512,pack.images().get("voxel").depth());
    }
    @Test void rejectsGraphicsAttachmentsInCompute()throws Exception {
        assertThrows(IOException.class,()->repository("\"compute\": \"shaders/voxel_seed.comp\"","\"outputs\": [\"slice\"], \"compute\": \"shaders/voxel_seed.comp\"").load("Voxels"));
    }
}
