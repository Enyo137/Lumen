package org.enyo.lumen.client.render;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LegacyMaterialMapTest {
    @Test void originalSolasClassifiesTallPlantHalvesAndNeverAnimatesNearbySolids()throws Exception{
        var root=java.nio.file.Path.of(System.getProperty("user.home"),"Downloads","Solas Shader V3.7b");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isDirectory(root));
        net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
        var pack=new org.enyo.lumen.client.pack.ShaderPackRepository(root.getParent()).load(root.getFileName().toString());
        var map=new LegacyMaterialMap(pack.legacy().properties());
        var half=net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;
        var plants=List.of(net.minecraft.world.level.block.Blocks.LILAC,net.minecraft.world.level.block.Blocks.SUNFLOWER,
            net.minecraft.world.level.block.Blocks.ROSE_BUSH,net.minecraft.world.level.block.Blocks.PEONY,
            net.minecraft.world.level.block.Blocks.TALL_GRASS,net.minecraft.world.level.block.Blocks.LARGE_FERN);
        int[] lowerIds={10305,10307,10309,10311,10318,10318};
        for(int i=0;i<plants.size();i++){
            assertEquals(lowerIds[i],map.block(plants.get(i).defaultBlockState().setValue(half,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER)));
            assertEquals(lowerIds[i]+1,map.block(plants.get(i).defaultBlockState().setValue(half,net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER)));
        }
        for(var block:List.of(net.minecraft.world.level.block.Blocks.OAK_LOG,net.minecraft.world.level.block.Blocks.COBBLESTONE_WALL,
                net.minecraft.world.level.block.Blocks.HAY_BLOCK,net.minecraft.world.level.block.Blocks.OAK_BUTTON,net.minecraft.world.level.block.Blocks.GRASS_BLOCK))
            for(var state:block.getStateDefinition().getPossibleStates()){
                int id=map.block(state);assertFalse(id>=10304&&id<=10319,"Solid block received a plant animation ID: "+state+" -> "+id);
            }
    }
    @Test void originalSelectorsHandleNamespacesAndAlternativePropertyValues(){
        var vanilla=LegacyMaterialMap.Selector.parse("oak_log:axis=x,z");assertEquals("minecraft:oak_log",vanilla.block());assertEquals(Set.of("x","z"),vanilla.properties().get("axis"));
        var modded=LegacyMaterialMap.Selector.parse("example:lamp:lit=true:waterlogged=false");assertEquals("example:lamp",modded.block());assertEquals(2,modded.properties().size());
        assertEquals("minecraft:stone",LegacyMaterialMap.Selector.parse("minecraft:stone").block());
        assertEquals("%minecraft:wool",LegacyMaterialMap.Selector.parse("%wool").block());
        var tag=LegacyMaterialMap.Selector.parse("%example:logs:axis=x,z");
        assertEquals("%example:logs",tag.block());assertEquals(Set.of("x","z"),tag.properties().get("axis"));
        assertThrows(IllegalArgumentException.class,()->LegacyMaterialMap.Selector.parse("stone:axis="));
        assertThrows(IllegalArgumentException.class,()->LegacyMaterialMap.Selector.parse("stone:axis=x:axis=y"));
    }
}
