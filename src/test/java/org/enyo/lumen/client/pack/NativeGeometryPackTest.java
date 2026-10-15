package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativeGeometryPackTest {
    @TempDir Path directory;
    private ShaderPackRepository repository(String before, String after) throws IOException {
        Path root = directory.resolve("Geometry");
        try (var files = Files.walk(Path.of("examples/Lumen-Geometry"))) {
            for (Path source : files.toList()) {
                Path destination = root.resolve(Path.of("examples/Lumen-Geometry").relativize(source));
                if (Files.isDirectory(source)) Files.createDirectories(destination); else Files.copy(source, destination);
            }
        }
        Path manifest = root.resolve("lumen.json");
        Files.writeString(manifest, Files.readString(manifest).replace(before, after));
        return new ShaderPackRepository(directory);
    }
    @Test void independentStagesCanShareMaterialTargetsAndFeedPostGraph() throws Exception {
        var pack = repository("unused", "unused").load("Geometry", Map.of("VIEW", "2"));
        assertEquals(Set.of("entity", "blockEntity", "hand"), pack.geometry().keySet());
        assertEquals(4, pack.geometry().get("entity").outputs().size());
        assertTrue(pack.geometry().get("hand").fragmentSource().contains("#define VIEW 2"));
        assertEquals("geometryData", pack.passes().getFirst().inputs().get("Data").source());
    }
    @Test void rejectsScaledGeometryAttachments() throws Exception {
        var repository = repository("\"geometryData\": {\"format\": \"RGBA32_FLOAT\"}", "\"geometryData\": {\"format\": \"RGBA32_FLOAT\", \"scale\": 0.5}");
        assertTrue(assertThrows(IOException.class, () -> repository.load("Geometry")).getMessage().contains("full-resolution"));
    }
    @Test void rejectsPersistentGeometryAttachments() throws Exception {
        var repository = repository("\"geometryData\": {\"format\": \"RGBA32_FLOAT\"}", "\"geometryData\": {\"format\": \"RGBA32_FLOAT\", \"persistent\": true}");
        assertThrows(IOException.class, () -> repository.load("Geometry"));
    }
    @Test void rejectsDuplicateGeometryOutputs() throws Exception {
        var repository = repository("[\"geometryData\", \"geometryNormal\", \"geometryAlbedo\", \"geometryDepth\"]", "[\"geometryData\", \"geometryData\"]");
        assertThrows(IOException.class, () -> repository.load("Geometry"));
    }
    @Test void rejectsNativeMainInsteadOfVertexHook() throws Exception {
        var repository = repository("\"entity\": {", "\"entity\": {\"vertex\": \"shaders/post.vert\",");
        assertTrue(assertThrows(IOException.class, () -> repository.load("Geometry")).getMessage().contains("LumenGeometryVertex"));
    }
}
