package org.enyo.lumen.mixin.client;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(ClientLevel.class)
public interface EnvironmentLevelAccessor {
    @Accessor("skyFlashTime") int lumen$lightningTicks();
}
