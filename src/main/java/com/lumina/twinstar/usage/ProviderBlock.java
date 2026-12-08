package com.lumina.twinstar.usage;

import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** What a pattern provider's logic says of the block it belongs to (put on it by a mixin), so the monitor can place it. */
public interface ProviderBlock {
    @Nullable BlockEntity twinstar$block();
}
