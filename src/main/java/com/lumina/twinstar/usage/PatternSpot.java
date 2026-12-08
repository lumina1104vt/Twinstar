package com.lumina.twinstar.usage;

import net.minecraft.core.GlobalPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;

/** A block of the network that holds patterns for an item: where it stands, what it is called, how many of its patterns make it. */
public record PatternSpot(GlobalPos at, Component name, int patterns) {
    public void write(RegistryFriendlyByteBuf buf) {
        buf.writeGlobalPos(at);
        ComponentSerialization.STREAM_CODEC.encode(buf, name);
        buf.writeVarInt(patterns);
    }

    public static PatternSpot read(RegistryFriendlyByteBuf buf) {
        return new PatternSpot(buf.readGlobalPos(), ComponentSerialization.STREAM_CODEC.decode(buf), buf.readVarInt());
    }
}
