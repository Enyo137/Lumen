package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ShaderPackRepositoryTest {
    @TempDir Path directory;
    private static final String MANIFEST = """
            {"formatVersion":1,"name":"Test","backend":"vulkan",
             "finalPass":{"vertex":"shaders/final.vert","fragment":"shaders/final.frag"}}
            """;

    private Path folder(String manifest) throws IOException {
        Path root = directory.resolve("Test");
        Files.createDirectories(root.resolve("shaders"));
        Files.writeString(root.resolve("lumen.json"), manifest);
        Files.writeString(root.resolve("shaders/final.vert"), "vertex");
        Files.writeString(root.resolve("shaders/final.frag"), "fragment");
        return root;
    }

    @Test void loadsFolder() throws IOException {
        folder(MANIFEST);
        var repository = new ShaderPackRepository(directory);
        var pack = repository.load("Test");
        assertEquals("Test", pack.name());
        assertEquals("vertex", pack.vertexSource());
        assertEquals("fragment", pack.fragmentSource());
        assertEquals(java.util.List.of("Test"), repository.list());
    }

    @Test void loadsZipAndClosesArchive() throws IOException {
        Path root = folder(MANIFEST);
        Path archive = directory.resolve("Test.zip");
        try (var zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (String file : new String[]{"lumen.json", "shaders/final.vert", "shaders/final.frag"}) {
                zip.putNextEntry(new ZipEntry(file));
                zip.write(Files.readAllBytes(root.resolve(file)));
                zip.closeEntry();
            }
        }
        assertEquals("fragment", new ShaderPackRepository(directory).load("Test.zip").fragmentSource());
        Files.delete(archive); // Also verifies no archive handle remains open on Windows.
    }

    @Test void rejectsPackTraversal() throws IOException {
        var repository = new ShaderPackRepository(directory);
        for (String name : new String[]{"../outside", "..", ".", "C:outside", "nested/pack", "nested\\pack"}) {
            assertThrows(IOException.class, () -> repository.load(name));
        }
    }

    @Test void rejectsShaderTraversal() throws IOException {
        folder(MANIFEST.replace("shaders/final.vert", "../outside.vert"));
        assertThrows(IOException.class, () -> new ShaderPackRepository(directory).load("Test"));
    }

    @Test void rejectsUnsupportedVersionAndBackend() throws IOException {
        Path root = folder(MANIFEST.replace("\"formatVersion\":1", "\"formatVersion\":3"));
        var repository = new ShaderPackRepository(directory);
        assertThrows(IOException.class, () -> repository.load("Test"));
        Files.writeString(root.resolve("lumen.json"), MANIFEST.replace("vulkan", "opengl"));
        assertThrows(IOException.class, () -> repository.load("Test"));
    }

    @Test void rejectsMalformedManifestAndMissingFiles() throws IOException {
        Path root = folder("{}");
        var repository = new ShaderPackRepository(directory);
        assertThrows(IOException.class, () -> repository.load("Test"));
        Files.writeString(root.resolve("lumen.json"), MANIFEST);
        Files.delete(root.resolve("shaders/final.frag"));
        assertThrows(IOException.class, () -> repository.load("Test"));
    }

    @Test void rejectsOversizedSource() throws IOException {
        Path root = folder(MANIFEST);
        Files.write(root.resolve("shaders/final.vert"), new byte[1024 * 1024 + 1]);
        assertThrows(IOException.class, () -> new ShaderPackRepository(directory).load("Test"));
    }
}
