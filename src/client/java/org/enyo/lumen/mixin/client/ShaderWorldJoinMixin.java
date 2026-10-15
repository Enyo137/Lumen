package org.enyo.lumen.mixin.client;

import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import org.enyo.lumen.client.gui.ShaderLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class ShaderWorldJoinMixin {
    @Inject(method = "doWorldLoad", at = @At("HEAD"), cancellable = true)
    private void lumen$prepareBeforeWorldLoad(LevelStorageAccess access, PackRepository packs, WorldStem stem,
            Optional<GameRules> rules, boolean newWorld, CallbackInfo ci) {
        var client = (Minecraft)(Object)this;
        if (ShaderLoadingScreen.beforeJoin(client, () -> client.doWorldLoad(access, packs, stem, rules, newWorld))) ci.cancel();
    }
}
