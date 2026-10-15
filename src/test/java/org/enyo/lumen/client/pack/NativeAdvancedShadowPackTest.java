package org.enyo.lumen.client.pack;

import java.io.IOException;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class NativeAdvancedShadowPackTest {
    @TempDir Path directory;
    private NativeShaderPack load(String before,String after) throws IOException {
        Path root=Path.of("examples/Lumen-Shadow-Advanced"), dest=directory.resolve("Advanced");
        try(var files=Files.walk(root)) {
            for(var source:files.toList()) {
                var target=dest.resolve(root.relativize(source));
                if(Files.isDirectory(source))Files.createDirectories(target);else Files.copy(source,target);
            }
        }
        var manifest=dest.resolve("lumen.json");Files.writeString(manifest,Files.readString(manifest).replace(before,after));
        return new ShaderPackRepository(directory).load("Advanced");
    }
    @Test void loadsAdvancedCastersAndOrderedShadowGraph() throws Exception {
        var pack=load("unused","unused");
        assertTrue(pack.shadow().translucent());assertTrue(pack.shadow().entities());assertTrue(pack.shadow().blockEntities());
        assertTrue(pack.shadow().moon());assertTrue(pack.shadow().depthMipmaps());
        assertEquals(2,pack.shadow().colors().size());assertEquals(3,pack.shadow().programs().size());
        assertTrue(pack.shadow().programs().get("terrain").vertexSource().contains("LumenShadowVertex"));
        assertEquals("shadow",pack.passes().get(0).stage());assertEquals("shadow",pack.passes().get(1).stage());
        assertEquals("post",pack.passes().get(2).stage());
    }
    @Test void rejectsUnavailableWorldSnapshotInShadowComposite() {
        assertThrows(IOException.class,()->load("\"ShadowDepth\": \"ShadowDepth\"","\"ShadowDepth\": \"WorldDepth\""));
    }
    @Test void rejectsUnconfiguredColorAttachment() {
        assertThrows(IOException.class,()->load("\"ShadowColor0\": \"ShadowColor0\"","\"ShadowColor0\": \"ShadowColor7\""));
    }
    @Test void rejectsShadowCompositeAfterPostProcessingStarts() {
        assertThrows(IOException.class,()->load("\"name\": \"shadowStatistics\", \"stage\": \"shadow\"","\"name\": \"shadowStatistics\", \"stage\": \"post\""));
    }
    @Test void rejectsInvalidShadowFrustum() {
        assertThrows(IOException.class,()->load("\"depthMipmaps\": true","\"depthMipmaps\": true, \"near\": 100, \"far\": 1"));
    }
    @Test void permitsBeforeWorldComputeBeforeShadowComposites() throws Exception {
        var pack=load("\"name\": \"shadowStatistics\", \"stage\": \"shadow\"","\"name\": \"shadowStatistics\", \"phase\": \"beforeWorld\"");
        assertTrue(pack.passes().getFirst().compute().beforeWorld());
        assertEquals("shadow",pack.passes().get(1).stage());
    }
    @Test void loadsCustomCasterIncludesFromNativeZip() throws Exception {
        Path root=Path.of("examples/Lumen-Shadow-Advanced");
        try(var zip=new java.util.zip.ZipOutputStream(Files.newOutputStream(directory.resolve("Advanced.zip")));var files=Files.walk(root)) {
            for(var source:files.filter(Files::isRegularFile).toList()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(root.relativize(source).toString().replace('\\','/')));
                Files.copy(source,zip);zip.closeEntry();
            }
        }
        var pack=new ShaderPackRepository(directory).load("Advanced.zip");
        assertEquals(3,pack.shadow().programs().size());
        assertTrue(pack.passes().get(2).fragmentSource().contains("uniform LumenShadow"));
    }
}
