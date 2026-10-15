package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.enyo.lumen.client.render.TemporalJitter;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import static org.junit.jupiter.api.Assertions.*;

class NativeGraphPackTest {
    @TempDir Path directory;

    private ShaderPackRepository repository(String modification, String replacement) throws IOException {
        Path root = directory.resolve("Graph");
        try (var files = Files.walk(Path.of("examples/Lumen-Graph-Test"))) {
            for (Path source : files.toList()) {
                Path target = root.resolve(Path.of("examples/Lumen-Graph-Test").relativize(source));
                if (Files.isDirectory(source)) Files.createDirectories(target); else Files.copy(source, target);
            }
        }
        Path manifest = root.resolve("lumen.json");
        Files.writeString(manifest, Files.readString(manifest).replace(modification, replacement));
        return new ShaderPackRepository(directory);
    }

    @Test void loadsGraphAndExpandsIncludesAndSettings() throws IOException {
        var pack = repository("unused", "unused").load("Graph", Map.of("GAIN", "0.5", "HISTORY", "false"));
        assertEquals(5, pack.passes().size());
        assertEquals(2, pack.passes().getFirst().outputs().size());
        assertTrue(pack.targets().get("temporal").history());
        assertEquals(32, pack.targets().get("bloom").resolveWidth(64));
        assertTrue(pack.passes().get(2).fragmentSource().contains("#define GAIN 0.5"));
        assertTrue(pack.passes().get(2).fragmentSource().contains("#define HISTORY 0"));
        assertTrue(pack.passes().get(2).fragmentSource().contains("uniform LumenCamera"));
        assertFalse(pack.passes().get(2).fragmentSource().contains("#include"));
        assertEquals("0.25", pack.profiles().get("DEFAULT").get("GAIN"));
        assertTrue(pack.textures().get("lookup").repeat());
    }

    @Test void rejectsMissingFeatures() throws IOException {
        var repo = repository("\"multipass\"", "\"voxel_compute\"");
        assertTrue(assertThrows(IOException.class, () -> repo.load("Graph")).getMessage().contains("voxel_compute"));
    }
    @Test void rejectsUndeclaredInput() throws IOException {
        var repo = repository("\"SceneColor\": \"SceneColor\"", "\"SceneColor\": \"missing\"");
        assertThrows(IOException.class, () -> repo.load("Graph"));
    }
    @Test void rejectsReadBeforeWriter() throws IOException {
        var repo = repository("\"SceneColor\": \"SceneColor\"", "\"SceneColor\": \"hdr\"");
        assertThrows(IOException.class, () -> repo.load("Graph"));
    }
    @Test void rejectsMismatchedMrtSizes() throws IOException {
        var repo = repository("\"aux\": {\"format\": \"RGBA16_UNORM\"}", "\"aux\": {\"format\": \"RGBA16_UNORM\", \"scale\": 0.5}");
        assertThrows(IOException.class, () -> repo.load("Graph"));
    }
    @Test void rejectsHistoryWithoutAllocation() throws IOException {
        var repo = repository("\"history\": true", "\"history\": false");
        assertThrows(IOException.class, () -> repo.load("Graph"));
    }
    @Test void rejectsIncludeCycleAndTraversal() throws IOException {
        var repo = repository("unused", "unused");
        Path include = directory.resolve("Graph/shaders/lib/uniforms.glsl");
        Files.writeString(include, "#include \"uniforms.glsl\"");
        assertThrows(IOException.class, () -> repo.load("Graph"));
        Files.writeString(include, "#include \"../../../outside.glsl\"");
        assertThrows(IOException.class, () -> repo.load("Graph"));
    }
    @Test void validatesOptionsAndBlocksInjectedDefinitions() throws IOException {
        var repo = repository("unused", "unused");
        assertThrows(IOException.class, () -> repo.load("Graph", Map.of("GAIN", "NaN")));
        assertThrows(IOException.class, () -> repo.load("Graph", Map.of("GAIN", "3")));
        assertThrows(IOException.class, () -> repo.load("Graph", Map.of("GAIN", "0.25\n#error injection")));
        assertThrows(IOException.class, () -> repo.load("Graph", Map.of("HISTORY", "sometimes")));
    }
    @Test void rejectsComputeStagesUntilBackendImplementationExists() throws IOException {
        var repo = repository("\"name\": \"prepare\"", "\"name\": \"prepare\", \"stage\": \"compute\"");
        assertThrows(IOException.class, () -> repo.load("Graph"));
    }
    @Test void jitterChangesClipSpaceByExactlyTheRequestedPixels() {
        var projection = new Matrix4f().perspective((float)Math.toRadians(70), 16f / 9, .05f, 100, true);
        var point = new Vector4f(1, 2, -10, 1);
        var unjittered = projection.transform(new Vector4f(point));
        var jitter = TemporalJitter.sample(0);
        TemporalJitter.apply(projection, jitter, 1920, 1080);
        var shifted = projection.transform(new Vector4f(point));
        assertEquals(jitter.x, (shifted.x / shifted.w - unjittered.x / unjittered.w) * 1920 / 2, 1e-4);
        assertEquals(jitter.y, (shifted.y / shifted.w - unjittered.y / unjittered.w) * 1080 / 2, 1e-4);
        assertEquals(TemporalJitter.sample(0), TemporalJitter.sample(8));
    }
}
