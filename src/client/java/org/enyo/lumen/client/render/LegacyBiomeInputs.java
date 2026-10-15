package org.enyo.lumen.client.render;

import java.util.OptionalInt;
import java.util.function.Predicate;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;

/** Iris's legacy category numbering and ordered vanilla tag classification. */
final class LegacyBiomeInputs {
    /** Optional/new biomes must never alias a real server biome or disable a pack. */
    static int biomeId(String name, java.util.function.ToIntFunction<net.minecraft.resources.Identifier> lookup) {
        var id = net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", name.substring(6).toLowerCase(java.util.Locale.ROOT));
        return Math.max(-1, lookup.applyAsInt(id));
    }
    private enum Category { NONE,TAIGA,EXTREME_HILLS,JUNGLE,MESA,PLAINS,SAVANNA,ICY,THE_END,BEACH,FOREST,OCEAN,DESERT,RIVER,SWAMP,MUSHROOM,NETHER,MOUNTAIN,UNDERGROUND }
    static OptionalInt constant(String name){
        if(name.startsWith("CAT_"))try{return OptionalInt.of(Category.valueOf(name.substring(4)).ordinal());}catch(IllegalArgumentException ignored){}
        return switch(name){case "PPT_NONE"->OptionalInt.of(0);case "PPT_RAIN"->OptionalInt.of(1);case "PPT_SNOW"->OptionalInt.of(2);default->OptionalInt.empty();};
    }
    static int category(Predicate<TagKey<Biome>> is){
        if(is.test(BiomeTags.WITHOUT_WANDERING_TRADER_SPAWNS))return Category.NONE.ordinal();
        if(is.test(BiomeTags.HAS_VILLAGE_SNOWY))return Category.ICY.ordinal();
        if(is.test(BiomeTags.IS_HILL))return Category.EXTREME_HILLS.ordinal();
        if(is.test(BiomeTags.IS_TAIGA))return Category.TAIGA.ordinal();
        if(is.test(BiomeTags.IS_OCEAN))return Category.OCEAN.ordinal();
        if(is.test(BiomeTags.IS_JUNGLE))return Category.JUNGLE.ordinal();
        if(is.test(BiomeTags.IS_FOREST))return Category.FOREST.ordinal();
        if(is.test(BiomeTags.IS_BADLANDS))return Category.MESA.ordinal();
        if(is.test(BiomeTags.IS_NETHER))return Category.NETHER.ordinal();
        if(is.test(BiomeTags.IS_END))return Category.THE_END.ordinal();
        if(is.test(BiomeTags.IS_BEACH))return Category.BEACH.ordinal();
        if(is.test(BiomeTags.HAS_DESERT_PYRAMID))return Category.DESERT.ordinal();
        if(is.test(BiomeTags.IS_RIVER))return Category.RIVER.ordinal();
        if(is.test(BiomeTags.ALLOWS_SURFACE_SLIME_SPAWNS))return Category.SWAMP.ordinal();
        if(is.test(BiomeTags.WITHOUT_ZOMBIE_SIEGES))return Category.MUSHROOM.ordinal();
        if(is.test(BiomeTags.IS_MOUNTAIN))return Category.MOUNTAIN.ordinal();
        return Category.PLAINS.ordinal();
    }
    static float rainfall(Biome biome){return ((org.enyo.lumen.mixin.client.BiomeClimateAccessor)(Object)biome).lumen$climateSettings().downfall();}
}
