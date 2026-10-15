package org.enyo.lumen.mixin.client;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Options;
import net.minecraft.client.PreferredGraphicsApi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs after Fabric's constructor test defaults; never changes normal launches. */
@Mixin(value = Options.class, priority = 900)
public abstract class TerrainTestOptionsMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void lumen$testVulkan(CallbackInfo ci) {
        if (FabricLoader.getInstance().isDevelopmentEnvironment() && (Boolean.getBoolean("lumen.waterSmokeTest") || Boolean.getBoolean("lumen.computeSmokeTest") || Boolean.getBoolean("lumen.pbrSmokeTest") || Boolean.getBoolean("lumen.geometrySmokeTest") || Boolean.getBoolean("lumen.terrainSmokeTest") || Boolean.getBoolean("lumen.guiSmokeTest") || Boolean.getBoolean("lumen.shadowSmokeTest"))) {
            ((Options)(Object)this).preferredGraphicsBackend().set(PreferredGraphicsApi.VULKAN);
        }
    }
}
