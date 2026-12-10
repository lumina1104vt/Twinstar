package com.lumina.twinstar.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.menu.me.crafting.CraftConfirmMenu;
import com.lumina.twinstar.service.HubForced;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * "Craft the missing ingredients" of a crafting terminal (what a recipe viewer's shift-click on + asks for) goes straight to AE2's confirm
 * screen, with no order screen in between, and so would be planned by AE2 for AE2's CPUs. Its planning is marked as the hub's to do (when
 * the grid has one), so the plan can run on the hub's CPU; AE2's confirm screen and its queue of missing items stay as they are.
 */
@Mixin(value = CraftConfirmMenu.class, remap = false)
public abstract class CraftConfirmMenuMixin {
    @WrapOperation(method = "openWithCraftingList", at = @At(value = "INVOKE",
            target = "Lappeng/menu/me/crafting/CraftConfirmMenu;planJob(Lappeng/api/stacks/AEKey;ILappeng/api/networking/crafting/CalculationStrategy;)Z"))
    private static boolean twinstar$planOnHub(CraftConfirmMenu menu, AEKey what, int amount, CalculationStrategy strategy,
                                              Operation<Boolean> original) {
        HubForced.set(true);
        try {
            return original.call(menu, what, amount, strategy);
        } finally {
            HubForced.set(false);
        }
    }
}
