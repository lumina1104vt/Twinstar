package com.lumina.twinstar.client;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import appeng.api.stacks.AEKey;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Keys that recipe viewers can only show as an item (a key type of an addon with no JEI or EMI form of its own): the addon says which item
 * stands for which key, and the bookmarks and the recipe data then carry the key, not the item.
 */
public final class KeyForms {
    private static final List<Function<ItemStack, AEKey>> KEYS = new CopyOnWriteArrayList<>();
    private static final List<Function<AEKey, ItemStack>> ITEMS = new CopyOnWriteArrayList<>();

    private KeyForms() {
    }

    /** {@code toKey} gives the key an item stands for (null: none); {@code toItem} the item that shows a key (empty: none). */
    public static void register(Function<ItemStack, AEKey> toKey, Function<AEKey, ItemStack> toItem) {
        KEYS.add(toKey);
        ITEMS.add(toItem);
    }

    public static @Nullable AEKey keyOf(ItemStack stack) {
        for (var form : KEYS) {
            AEKey key = form.apply(stack);
            if (key != null)
                return key;
        }
        return null;
    }

    public static ItemStack itemOf(AEKey key) {
        for (var form : ITEMS) {
            ItemStack stack = form.apply(key);
            if (!stack.isEmpty())
                return stack;
        }
        return ItemStack.EMPTY;
    }
}
