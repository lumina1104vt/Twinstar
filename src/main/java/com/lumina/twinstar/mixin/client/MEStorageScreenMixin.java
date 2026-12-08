package com.lumina.twinstar.mixin.client;

import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.common.MEStorageScreen;
import appeng.client.gui.style.ScreenStyle;
import appeng.menu.me.common.MEStorageMenu;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * One button on the left toolbar of the terminals (ME terminal, crafting, pattern and the wireless ones): it opens the engine's
 * pages, which all come back to the same terminal.
 */
@Mixin(value = MEStorageScreen.class, remap = false)
public abstract class MEStorageScreenMixin<C extends MEStorageMenu> extends AEBaseScreen<C> {
    public MEStorageScreenMixin(C menu, Inventory playerInventory, Component title, ScreenStyle style) {
        super(menu, playerInventory, title, style);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void twinstar$toolbar(C menu, Inventory playerInventory, Component title, ScreenStyle style, CallbackInfo ci) {
        addToLeftToolbar(com.lumina.twinstar.client.TerminalTabs.toolbarButton(() -> this, this::twinstar$stored));
    }

    /** What the terminal lists, with how much of each. */
    @Unique
    private java.util.Map<appeng.api.stacks.AEKey, Long> twinstar$stored() {
        var out = new java.util.LinkedHashMap<appeng.api.stacks.AEKey, Long>();
        var repo = getMenu().getClientRepo();
        if (repo != null)
            for (var e : repo.getAllEntries())
                if (e.getWhat() != null)
                    out.merge(e.getWhat(), e.getStoredAmount(), Long::sum);
        return out;
    }
}
