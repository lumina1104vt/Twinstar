package com.lumina.twinstar.api;

import net.minecraft.core.GlobalPos;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Every {@link HostLocator} there is; mods add theirs once at start-up. */
public final class HostLocators {
    private static final List<HostLocator> LOCATORS = new CopyOnWriteArrayList<>();

    private HostLocators() {
    }

    /** Adds a locator (the same instance twice is kept once). */
    public static void register(HostLocator locator) {
        if (!LOCATORS.contains(locator))
            LOCATORS.add(locator);
    }

    /** What the first locator that knows {@code host} says; null when none does. */
    public static @Nullable GlobalPos locate(Object host) {
        for (HostLocator locator : LOCATORS) {
            try {
                GlobalPos at = locator.locate(host);
                if (at != null)
                    return at;
            } catch (RuntimeException | LinkageError e) {
                // a locator the other mod has outgrown: the monitor's own way is tried
            }
        }
        return null;
    }

    /** The machine a part belongs to when a locator knows it; {@code host} itself otherwise. */
    public static Object unwrap(Object host) {
        for (HostLocator locator : LOCATORS) {
            try {
                Object machine = locator.machineOf(host);
                if (machine != null)
                    return machine;
            } catch (RuntimeException | LinkageError e) {
                // a locator the other mod has outgrown
            }
        }
        return host;
    }
}
