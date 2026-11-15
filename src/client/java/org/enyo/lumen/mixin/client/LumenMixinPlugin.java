package org.enyo.lumen.mixin.client;

import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Avoids resolving optional Sodium targets when Sodium is absent. */
public final class LumenMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) { }
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) { return true; }
    @Override public void acceptTargets(Set<String> ownTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() {
        var mixins = new ArrayList<String>();
        if (FabricLoader.getInstance().isModLoaded("sodium")) mixins.addAll(List.of("SodiumTerrainMixin", "SodiumShaderAccessor", "SodiumShadowAccessor", "SodiumShadowBatchMixin", "SodiumDrawFlagsAccessor", "SodiumTerrainStateMixin", "SodiumTerrainStampMixin", "SodiumUploadBudgetMixin", "SodiumTerrainListsMixin", "SodiumOitSortingMixin"));
        if (FabricLoader.getInstance().isModLoaded("bad-apple")) mixins.add("BadAppleBlurMixin");
        if (FabricLoader.getInstance().isModLoaded("distanthorizons")) mixins.addAll(List.of("DistantHorizonsRendererMixin", "DistantHorizonsFadeMixin"));
        return mixins;
    }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
