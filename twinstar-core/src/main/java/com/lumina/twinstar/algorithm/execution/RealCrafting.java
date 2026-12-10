package com.lumina.twinstar.algorithm.execution;

import com.lumina.twinstar.algorithm.model.Amount;
import org.jetbrains.annotations.Nullable;

/**
 * Runs the real recipe of a crafting pattern the hub finishes itself (the world's side of it: the engine knows only item ids). What the
 * recipe makes and leaves behind comes from the items actually taken, so a tool of another mod that does not wear out, or one that does,
 * is handled as the recipe says.
 */
public interface RealCrafting {
    /** Whether this pattern is one whose recipe can be run. */
    boolean handles(Object pattern);

    /**
     * One run made from {@code slotItems} (one item id per slot of the pattern, in its order): the products and what the recipe leaves
     * behind. Null when the recipe does not take these items.
     */
    @Nullable Outcome craft(Object pattern, int[] slotItems);

    /**
     * The entry of {@code after} that is the item {@code before} again in another state of wear (the same tool, hurt), or -1 when the recipe
     * leaves none (it broke, or it is used up).
     */
    int worn(int before, Outcome after);

    /** Item ids and the amounts of one run. */
    record Outcome(int[] items, Amount[] amounts) {
    }
}
