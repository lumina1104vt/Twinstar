package com.lumina.twinstar.algorithm.ae2;

import com.lumina.twinstar.algorithm.ae2.AEKeyCodec;

import appeng.api.stacks.AEKey;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;

/**
 * Read only: patterns encoded by older versions mark here the outputs that only came with some probability. Nothing
 * writes it any more; {@link PatternCompiler} leaves those outputs out of such patterns.
 */
public record OldChances(List<Entry> entries) {
    public record Entry(AEKey key, double chance) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                AEKeyCodec.KEY.fieldOf("key").forGetter(Entry::key),
                Codec.DOUBLE.fieldOf("chance").forGetter(Entry::chance)).apply(i, Entry::new));
    }

    public static final Codec<OldChances> CODEC = Entry.CODEC.listOf()
            .xmap(OldChances::new, OldChances::entries);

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
