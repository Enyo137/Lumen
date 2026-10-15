package org.enyo.lumen.client.pack;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class EnginePackTest {
    @TempDir Path directory;
    private NativeShaderPack load(Consumer<JsonObject> edit)throws Exception {
        var source=Path.of("examples/Lumen-Engine");var root=directory.resolve("Engine");
        try(var paths=Files.walk(source)){for(var path:paths.toList()){var target=root.resolve(source.relativize(path));if(Files.isDirectory(path))Files.createDirectories(target);else Files.copy(path,target);}}
        var file=root.resolve("lumen.json");var json=JsonParser.parseString(Files.readString(file)).getAsJsonObject();edit.accept(json);Files.writeString(file,json.toString());
        return new ShaderPackRepository(directory).load("Engine");
    }
    @Test void installsReadOnlyCanonicalImagesAndSpecialStages()throws Exception {
        var pack=load(j->{});assertEquals(9,pack.images().size());
        assertFalse(pack.images().get("lumen_materials").geometryWrites());
        assertTrue(pack.geometry().keySet().containsAll(java.util.Set.of("particles","clouds","weather")));
        assertEquals(501,pack.materials().blocks().get("minecraft:oak_log[axis=x]"));
    }
    @Test void rejectsOversizedCanonicalSnapshot() {
        assertThrows(IOException.class,()->load(j->{var grid=j.getAsJsonObject("materials").getAsJsonObject("worldData");for(String axis:java.util.List.of("width","height","depth"))grid.addProperty(axis,128);}));
    }
    @Test void rejectsBlockRulesWithoutCanonicalVolume() {
        assertThrows(IOException.class,()->load(j->j.getAsJsonObject("materials").remove("worldData")));
    }
    @Test void rejectsComputeWritesToCanonicalBlockData() {
        assertThrows(IOException.class,()->load(j->j.getAsJsonArray("passes").get(0).getAsJsonObject().getAsJsonArray("writes").add("lumen_materials")));
    }
    @Test void reservesEngineImageNamespace() {
        assertThrows(IOException.class,()->load(j->j.getAsJsonObject("images").add("lumen_custom",j.getAsJsonObject("images").get("voxel").deepCopy())));
    }
    @Test void reservesGeneratedLayerTargets() {
        assertThrows(IOException.class,()->load(j->j.getAsJsonObject("targets").add("_lumen_layer_1_custom",j.getAsJsonObject("targets").get("stateData").deepCopy())));
    }
    @Test void rejectsRequiredBakedTangentsWithoutBakedModels() {
        assertThrows(IOException.class,()->load(j->{j.add("requires",JsonParser.parseString("[\"baked_model_tangents\"]"));j.getAsJsonObject("materials").getAsJsonObject("worldData").addProperty("bakedModels",false);}));
    }
    @Test void rejectsRequiredLayeredRefractionWithoutSurface() {
        assertThrows(IOException.class,()->load(j->j.add("requires",JsonParser.parseString("[\"layered_refraction\"]"))));
    }
    @Test void loadsCachedWorldDataAndFilteredCompanions()throws Exception{
        var pack=load(j->j.getAsJsonObject("materials").addProperty("textureFormat","labpbr"));
        assertTrue(pack.materials().mipmaps());assertTrue(pack.materials().linear());
        assertEquals("labpbr",pack.materials().textureFormat());
        assertTrue(pack.materials().worldData().retainUnloaded());assertEquals(65536,pack.materials().worldData().cacheSections());
        assertTrue(pack.passes().getFirst().compute().onWorldDataChange());
        assertTrue(pack.geometry().containsKey("distantTerrain"));
    }
    @Test void rejectsUnboundedSectionRetention(){
        assertThrows(IOException.class,()->load(j->j.getAsJsonObject("materials").getAsJsonObject("worldData").addProperty("cacheSections",1048577)));
    }
    @Test void rejectsUnknownPbrFilteringConvention(){
        assertThrows(IOException.class,()->load(j->j.getAsJsonObject("materials").addProperty("textureFormat","invented")));
    }
    @Test void rejectsDirtyOnlyComputeWhoseResultsAreClearedEachFrame(){
        assertThrows(IOException.class,()->load(j->j.getAsJsonObject("images").getAsJsonObject("lightA").addProperty("persistent",false)));
    }
    @Test void rejectsDirtyOnlyComputeInPostPhase(){
        assertThrows(IOException.class,()->load(j->j.getAsJsonArray("passes").get(0).getAsJsonObject().addProperty("phase","post")));
    }
}
