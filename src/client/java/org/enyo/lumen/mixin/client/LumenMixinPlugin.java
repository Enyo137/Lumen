package org.enyo.lumen.mixin.client;

import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Registers Sodium hooks and resolves integrations for installed optional mods. */
public final class LumenMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) { }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { for (String p : System.getProperty("lumen.debug.skipMixins", "").split(",")) if (!p.isEmpty() && mixinClassName.substring(mixinClassName.lastIndexOf(46) + 1).startsWith(p)) return false; return true; }
    @Override public void acceptTargets(Set<String> ownTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() {
        var mixins = new ArrayList<>(List.of("SodiumTerrainMixin", "SodiumShaderAccessor", "SodiumShadowAccessor", "SodiumShadowBatchMixin", "SodiumTerrainStateMixin", "SodiumTerrainStampMixin", "SodiumUploadBudgetMixin", "SodiumTerrainListsMixin", "SodiumFramerateCeilingMixin", "SodiumFramerateLabelMixin"));
        if (FabricLoader.getInstance().isModLoaded("sodium") && org.enyo.lumen.client.render.TerrainOptions.CACHE_LOCALITY) {
            mixins.addAll(List.of("SodiumRegionCapacityMixin", "SodiumSectionAlignmentMixin"));
        }
        if (FabricLoader.getInstance().isModLoaded("bad-apple")) mixins.add("BadAppleBlurMixin");
        if (FabricLoader.getInstance().isModLoaded("distanthorizons")) mixins.addAll(List.of("DistantHorizonsRendererMixin", "DistantHorizonsFadeMixin"));
        return mixins;
    }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
