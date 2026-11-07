package org.enyo.lumen.mixin.client;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import org.enyo.lumen.client.crowd.CrowdOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Crowd tick cost: Player.tick asks isEquipped(TURTLE_HELMET) every tick for every player, and
 * vanilla looks up each slot's EQUIPPABLE component before checking the item. The same two pure
 * checks, item first, give the same answer without the six component-map lookups.
 */
@Mixin(Player.class)
public abstract class CrowdPlayerTickMixin {
    @Inject(method = "isEquipped", at = @At("HEAD"), cancellable = true)
    private void lumenCrowd$isEquipped(Item item, CallbackInfoReturnable<Boolean> cir) {
        if (!CrowdOptions.TICK_SHORTCUTS) return;
        Player self = (Player) (Object) this;
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            ItemStack stack = self.getItemBySlot(slot);
            if (!stack.is(item)) continue;
            Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
            if (equippable != null && equippable.slot() == slot) {
                cir.setReturnValue(true);
                return;
            }
        }
        cir.setReturnValue(false);
    }
}
