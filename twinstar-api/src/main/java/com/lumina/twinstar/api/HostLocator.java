package com.lumina.twinstar.api;

import net.minecraft.core.GlobalPos;
import org.jetbrains.annotations.Nullable;

/**
 * Says where a block of another mod stands, for the usage monitor: the host is some object a network call came from (a machine, or
 * a part of one such as a trait), and this names the block it belongs to. Only that: nothing about what the block holds or does.
 * A mod's locator is typed, so it is resolved once when it is registered and a call costs no more than a normal one. Registered
 * with {@link HostLocators}.
 */
public interface HostLocator {
    /** The block {@code host} belongs to, or null when this locator does not know it. */
    @Nullable GlobalPos locate(Object host);

    /** The machine {@code host} is a part of (a trait of a machine), or null when it is not one this locator knows. */
    default @Nullable Object machineOf(Object host) {
        return null;
    }
}
