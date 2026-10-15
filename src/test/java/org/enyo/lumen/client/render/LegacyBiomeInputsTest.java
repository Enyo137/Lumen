package org.enyo.lumen.client.render;

import java.util.Set;
import net.minecraft.tags.BiomeTags;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LegacyBiomeInputsTest {
    @Test void unavailableBiomeConstantsCannotMatchServerBiomes() {
        var ids = java.util.Map.of(net.minecraft.resources.Identifier.parse("minecraft:plains"), 7);
        var expressions = new org.enyo.lumen.client.pack.LegacyExpressions(java.util.Map.of(
            "uniform.bool.missing", "in(biome,BIOME_SULFUR_CAVES,BIOME_PALE_GARDEN)",
            "uniform.bool.present", "biome == BIOME_PLAINS"));
        var result = expressions.evaluate(name -> name.equals("biome") ? 7 : LegacyBiomeInputs.biomeId(name, id -> ids.getOrDefault(id, -1)), .016, true);
        assertEquals(0, result.get("missing")); assertEquals(1, result.get("present"));
        assertEquals(-1, LegacyBiomeInputs.biomeId("BIOME_SULFUR_CAVES", id -> -1));
        assertEquals(0, LegacyBiomeInputs.biomeId("BIOME_PLAINS", id -> 0));
    }
    @Test void categoryPriorityAndConstantsMatchIris(){
        assertEquals(7,LegacyBiomeInputs.category(Set.of(BiomeTags.HAS_VILLAGE_SNOWY,BiomeTags.IS_TAIGA)::contains));
        assertEquals(0,LegacyBiomeInputs.category(Set.of(BiomeTags.WITHOUT_WANDERING_TRADER_SPAWNS,BiomeTags.IS_END)::contains));
        assertEquals(16,LegacyBiomeInputs.category(Set.of(BiomeTags.IS_NETHER)::contains));
        assertEquals(8,LegacyBiomeInputs.category(Set.of(BiomeTags.IS_END)::contains));
        assertEquals(5,LegacyBiomeInputs.category(tag->false));
        assertEquals(12,LegacyBiomeInputs.constant("CAT_DESERT").orElseThrow());
        assertEquals(4,LegacyBiomeInputs.constant("CAT_MESA").orElseThrow());
        assertEquals(6,LegacyBiomeInputs.constant("CAT_SAVANNA").orElseThrow());
        assertEquals(1,LegacyBiomeInputs.constant("PPT_RAIN").orElseThrow());
        assertEquals(2,LegacyBiomeInputs.constant("PPT_SNOW").orElseThrow());
        assertTrue(LegacyBiomeInputs.constant("CAT_UNKNOWN").isEmpty());
    }
}
