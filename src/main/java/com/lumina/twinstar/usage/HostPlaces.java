package com.lumina.twinstar.usage;

import com.lumina.bridge.Place;
import com.lumina.twinstar.api.HostLocators;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where a machine of another mod stands, for the monitor. AE2's own hosts (a block entity, or a part) are known; any other one is
 * named by a {@link com.lumina.twinstar.api.HostLocator} that mod's compat code registers. Nothing is looked up by name or
 * reflection here, and a host nobody can place is logged once by its class so a locator can be added for it.
 */
public final class HostPlaces {
    private HostPlaces() {
    }

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final Set<String> SEEN = ConcurrentHashMap.newKeySet();

    /** True for what AE2 (and the mods that build on its blocks) put in a world: those are hooked where they send. */
    public static boolean isBlockEntityHost(@Nullable Object host) {
        return host instanceof BlockEntity || host instanceof appeng.parts.AEBasePart;
    }

    /**
     * What an action source's host really is: they are often a lambda that only hands out the grid node, so it is the node's owner,
     * and the machine a locator knows it to be a part of. Null when there is no host.
     */
    public static @Nullable Object realHost(@Nullable appeng.api.networking.security.IActionHost host) {
        if (host == null)
            return null;
        Object who = host;
        try {
            var node = host.getActionableNode();
            if (node != null && node.getOwner() != null)
                who = node.getOwner();
        } catch (RuntimeException e) {
            // keep what we have
        }
        return isBlockEntityHost(who) ? who : HostLocators.unwrap(who);
    }

    /** A machine that takes material from the network (by its class names: input, stocking, a pattern buffer). */
    public static boolean isInputSide(Object host) {
        for (Class<?> c = host.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            String n = c.getSimpleName();
            if (n.contains("Input") || n.contains("Stocking") || n.contains("PatternBuffer"))
                return true;
        }
        return false;
    }

    public static @Nullable Place placeOf(@Nullable Object host) {
        if (host == null)
            return null;
        Place place = null;
        if (host instanceof BlockEntity be)
            place = TransferSites.placeOf(be);
        else if (host instanceof appeng.parts.AEBasePart part)
            place = TransferSites.placeOf(part.getBlockEntity());
        else if (host instanceof ProviderBlock provider)
            place = TransferSites.placeOf(provider.twinstar$block());
        else {
            net.minecraft.core.GlobalPos named = HostLocators.locate(host);
            if (named != null)
                place = com.lumina.bridge.Positions.of(named);
            else if (!host.getClass().getName().contains("$$Lambda") && SEEN.add(host.getClass().getName()))
                LOGGER.info("[monitor] cannot place of {}: no HostLocator knows it", host.getClass().getName());
        }
        return place;
    }
}
