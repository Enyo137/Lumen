package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativeTerrainPackTest {
    @TempDir Path directory;
    private ShaderPackRepository repository(String before, String after) throws IOException {
        Path root = directory.resolve("Terrain");
        try (var files = Files.walk(Path.of("examples/Lumen-Terrain"))) {
            for (Path source : files.toList()) {
                Path destination = root.resolve(Path.of("examples/Lumen-Terrain").relativize(source));
                if (Files.isDirectory(source)) Files.createDirectories(destination); else Files.copy(source, destination);
            }
        }
        Path manifest = root.resolve("lumen.json");
        Files.writeString(manifest, Files.readString(manifest).replace(before, after));
        return new ShaderPackRepository(directory);
    }
    @Test void geometryOutputsAreAvailableToPostGraphWithoutPostWriter() throws Exception {
        var pack = repository("unused", "unused").load("Terrain", Map.of("EXPOSURE", "2"));
        assertEquals(5, pack.terrain().outputs().size());
        assertTrue(pack.terrain().layers().contains("cutout"));
        assertTrue(pack.terrain().fragmentSource().contains("#define EXPOSURE 2.0"));
        assertTrue(pack.requiredFeatures().contains("terrain_materials"));
    }
    @Test void rejectsScaledGeometryAttachments() throws Exception {
        var repository = repository("\"terrainHdr\": {\"format\": \"RGBA16_FLOAT\"}", "\"terrainHdr\": {\"format\": \"RGBA16_FLOAT\", \"scale\": 0.5}");
        assertTrue(assertThrows(IOException.class, () -> repository.load("Terrain")).getMessage().contains("full-resolution"));
    }
    @Test void rejectsPersistentGeometryAttachments() throws Exception {
        var repository = repository("\"terrainHdr\": {\"format\": \"RGBA16_FLOAT\"}", "\"terrainHdr\": {\"format\": \"RGBA16_FLOAT\", \"persistent\": true}");
        assertThrows(IOException.class, () -> repository.load("Terrain"));
    }
    @Test void rejectsDuplicateGeometryOutputs() throws Exception {
        var repository = repository("\"outputs\": [\"terrainHdr\", \"terrainNormal\", \"terrainAlbedo\", \"terrainLight\", \"terrainDepth\"]", "\"outputs\": [\"terrainHdr\", \"terrainHdr\"]");
        assertThrows(IOException.class, () -> repository.load("Terrain"));
    }
    @Test void rejectsEntityLayerPretendingToBeTerrain() throws Exception {
        var repository = repository("\"layers\": [\"solid\", \"cutout\"]", "\"layers\": [\"entities\"]");
        assertThrows(IOException.class, () -> repository.load("Terrain"));
    }
}
