package com.lumina.twinstar.service;

/**
 * Set while a player's request is being planned that must go to the hub although a player asked (AE2's "craft the missing
 * ingredients" of a crafting terminal, which has no order screen to ask the engine itself). Server thread only.
 */
public final class HubForced {
    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> false);

    private HubForced() {
    }

    public static boolean active() {
        return ACTIVE.get();
    }

    public static void set(boolean on) {
        ACTIVE.set(on);
    }
}
