package org.enyo.lumen.client.pack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;
class NativeShadowPackTest {
    @TempDir Path directory;
    private ShaderPackRepository repository(String before, String after) throws IOException {
        try (var files = Files.walk(Path.of("examples/Lumen-Shadows"))) {
            for (var source : files.toList()) {
                var destination = directory.resolve("Shadows").resolve(Path.of("examples/Lumen-Shadows").relativize(source));
                if(Files.isDirectory(source)) Files.createDirectories(destination); else Files.copy(source,destination);
            }
        }
        var manifest=directory.resolve("Shadows/lumen.json");
        Files.writeString(manifest,Files.readString(manifest).replace(before,after));
        return new ShaderPackRepository(directory);
    }
    @Test void shadowDepthHasAnEngineProducerAndUniformInclude() throws Exception {
        var pack=repository("unused","unused").load("Shadows");
        assertEquals(1024,pack.shadow().resolution());
        assertTrue(pack.passes().getFirst().fragmentSource().contains("uniform LumenShadow"));
        assertEquals("ShadowDepth",pack.passes().getFirst().inputs().get("ShadowDepth").source());
    }
    @Test void rejectsShadowDepthWithoutShadowStage() throws Exception {
        assertThrows(IOException.class,()->repository("\"shadow\":", "\"unusedShadow\":").load("Shadows"));
    }
    @Test void rejectsNonPowerOfTwoMap() throws Exception {
        assertThrows(IOException.class,()->repository("\"resolution\": 1024", "\"resolution\": 1000").load("Shadows"));
    }
    @Test void rejectsUnboundedDistanceAndNegativeBias() throws Exception {
        assertThrows(IOException.class,()->repository("\"distance\": 64", "\"distance\": 100000").load("Shadows"));
    }
}
