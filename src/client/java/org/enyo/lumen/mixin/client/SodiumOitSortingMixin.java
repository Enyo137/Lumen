package org.enyo.lumen.mixin.client;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import org.enyo.lumen.client.render.FastTransparency;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sodium keeps sorting translucent terrain while Improved Transparency (OIT) is on, though OIT
 * ignores draw order; vanilla stops. Sorting is turned off for as long as OIT is on.
 */
@Mixin(value = SodiumWorldRenderer.class, remap = false)
public abstract class SodiumOitSortingMixin {
    @Shadow private boolean useTranslucencySorting;
    @Shadow private ClientLevel level;
    @Shadow public abstract void reload();
    /** Whether Sodium itself would sort (it never sorts in a development environment unless asked). */
    @Unique private boolean lumen$sodiumSorts;
    /** Whether the current renderer was built with sorting off for OIT. */
    @Unique private boolean lumen$builtForOit;

    @Inject(method = "initRenderer", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lnet/caffeinemc/mods/sodium/client/render/SodiumWorldRenderer;useTranslucencySorting:Z"))
    private void lumen$noSortingUnderOit(CallbackInfo ci) {
        lumen$sodiumSorts = useTranslucencySorting;
        lumen$builtForOit = FastTransparency.skipSodiumSorting && FastTransparency.oitWanted();
        if (lumen$builtForOit) useTranslucencySorting = false;
    }

    // Toggling the option reloads Sodium already; a Lumen shaderpack switching on or off
    // (which forces classic transparency) may not, so follow it here, as Sodium follows
    // render-distance changes at the same point.
    @Inject(method = "setupTerrain", at = @At("HEAD"))
    private void lumen$followOit(CallbackInfo ci) {
        if (level == null || !lumen$sodiumSorts) return;
        if ((FastTransparency.skipSodiumSorting && FastTransparency.oitWanted()) != lumen$builtForOit) reload();
    }
}
