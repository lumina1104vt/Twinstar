package com.lumina.twinstar.algorithm.ae2;

import appeng.api.stacks.AEKey;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/**
 * Read only: patterns encoded by older versions mark here the outputs that only came with some probability. Nothing
 * writes it any more; it stays registered so such pattern items still load, and {@link PatternCompiler} leaves those
 * outputs out.
 */
public record OldChances(List<Entry> entries) {
    public record Entry(AEKey key, double chance) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                AEKey.CODEC.fieldOf("key").forGetter(Entry::key),
                Codec.DOUBLE.fieldOf("chance").forGetter(Entry::chance)).apply(i, Entry::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                AEKey.STREAM_CODEC, Entry::key, ByteBufCodecs.DOUBLE, Entry::chance, Entry::new);
    }

    public static final Codec<OldChances> CODEC = Entry.CODEC.listOf()
            .xmap(OldChances::new, OldChances::entries);
    public static final StreamCodec<RegistryFriendlyByteBuf, OldChances> STREAM_CODEC = Entry.STREAM_CODEC
            .apply(ByteBufCodecs.list()).map(OldChances::new, OldChances::entries);

    public OldChances {
        entries = List.copyOf(entries);
    }

    /** {@code key} was marked as only coming sometimes. */
    public boolean has(AEKey key) {
        for (Entry e : entries)
            if (e.key().equals(key) && e.chance() < 1)
                return true;
        return false;
    }
}
