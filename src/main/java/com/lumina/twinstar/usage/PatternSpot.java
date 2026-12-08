package com.lumina.twinstar.usage;

import net.minecraft.core.GlobalPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;

/** A block of the network that holds patterns for an item: where it stands, what it is called, how many of its patterns make it. */
public record PatternSpot(GlobalPos at, Component name, int patterns) {
    public void write(FriendlyByteBuf buf) {
        buf.writeGlobalPos(at);
        buf.writeComponent(name);
        buf.writeVarInt(patterns);
    }

    public static PatternSpot read(FriendlyByteBuf buf) {
        return new PatternSpot(buf.readGlobalPos(), buf.readComponent(), buf.readVarInt());
    }
}
