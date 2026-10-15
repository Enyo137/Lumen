package org.enyo.lumen.client;

import java.nio.file.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class LumenSettingsTest {
    @TempDir Path root;
    @Test void disablingRemembersPackAndOptionsAcrossRestarts()throws Exception{
        Path file=root.resolve("lumen.properties");var settings=new LumenSettings(file);
        settings.select("My Pack.zip");settings.setOptions("My Pack.zip",Map.of("QUALITY","2"));settings.select("");
        settings=new LumenSettings(file);assertEquals("",settings.selectedPack());assertEquals("My Pack.zip",settings.lastSelectedPack());
        assertEquals(Map.of("QUALITY","2"),settings.options(settings.lastSelectedPack()));
        settings.select(settings.lastSelectedPack());assertEquals("My Pack.zip",new LumenSettings(file).selectedPack());
        settings.select("Other Pack");settings.select("");assertEquals("Other Pack",new LumenSettings(file).lastSelectedPack());
    }
    @Test void existingSettingsWithoutRememberedPackMigrate()throws Exception{
        Path file=root.resolve("lumen.properties");Files.writeString(file,"shaderPack=Existing\n");
        var settings=new LumenSettings(file);assertEquals("Existing",settings.lastSelectedPack());settings.select("");
        assertEquals("Existing",new LumenSettings(file).lastSelectedPack());
    }
}
