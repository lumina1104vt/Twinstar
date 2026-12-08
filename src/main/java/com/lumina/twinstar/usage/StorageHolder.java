package com.lumina.twinstar.usage;

import net.minecraft.core.GlobalPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;

/**
 * One place in the network that holds an item: what it is, where it stands, how much, and whether it never runs out. {@code kind}
 * says what sort of place: a disk in a drive or in a machine ({@link #DISK}), or a block the network reads from outside, such as
 * a chest behind a storage bus ({@link #EXTERNAL}), whose position is that block's own.
 */
public record StorageHolder(@Nullable GlobalPos at, Component name, BigInteger amount, boolean endless, int kind) {
    public static final int DISK = 0, EXTERNAL = 1;

    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(at != null);
        if (at != null)
            buf.writeGlobalPos(at);
        buf.writeComponent(name);
        buf.writeUtf(amount.toString());
        buf.writeBoolean(endless);
        buf.writeByte(kind);
    }

    public static StorageHolder read(FriendlyByteBuf buf) {
        GlobalPos at = buf.readBoolean() ? buf.readGlobalPos() : null;
        return new StorageHolder(at, buf.readComponent(), new BigInteger(buf.readUtf()), buf.readBoolean(), buf.readByte());
    }
}
