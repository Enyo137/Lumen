package org.enyo.lumen.client.render;

import java.util.Set;

/** Deliberately narrow: resource packs may replace these sprites without changing their names. */
public final class SmallPlants {
    private SmallPlants() {}
    public static final Set<String> NAMES=Set.of("oxeye_daisy","dandelion","poppy","blue_orchid","allium","azure_bluet","red_tulip","orange_tulip","white_tulip","pink_tulip","cornflower","lily_of_the_valley","wither_rose","short_grass","fern");
    public static boolean sprite(String namespace,String path) {
        return namespace.equals("minecraft") && path.startsWith("block/") && NAMES.contains(path.substring(6));
    }
    public static boolean block(net.minecraft.world.level.block.state.BlockState state) {
        var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return id.getNamespace().equals("minecraft") && NAMES.contains(id.getPath());
    }
}
