package com.lumina.twinstar.usage;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.menu.AEBaseMenu;
import com.lumina.twinstar.Twinstar;
import com.lumina.twinstar.order.OrderFlow;
import com.lumina.twinstar.service.TwinStarService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Where the patterns that make an item are kept: the crafting status screen asks (a double click on an item), the server answers
 * with the blocks of the network behind the open AE2 menu that hold such patterns, and the client lights them up.
 */
public final class PatternSitePackets {
    private PatternSitePackets() {
    }

    /** Most blocks sent back. */
    private static final int MAX_SPOTS = 64;

    public record Request(AEKey key) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Twinstar.MODID, "pattern_site_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.of(
                (buf, r) -> AEKey.writeKey(buf, r.key), buf -> new Request(AEKey.readKey(buf)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Request r, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof AEBaseMenu menu)
                        || !(menu.getTarget() instanceof IActionHost host))
                    return;
                IGrid grid = OrderFlow.gridOf(host);
                if (grid == null || !(grid.getService(com.lumina.twinstar.api.ITwinStarService.class) instanceof TwinStarService service))
                    return;
                List<PatternSpot> spots = service.patternSpotsOf(r.key);
                if (spots.size() > MAX_SPOTS)
                    spots = new ArrayList<>(spots.subList(0, MAX_SPOTS));
                PacketDistributor.sendToPlayer(player, new Reply(spots));
            });
        }
    }

    public record Reply(List<PatternSpot> spots) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Twinstar.MODID, "pattern_site_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> STREAM_CODEC = StreamCodec.of((buf, r) -> {
            buf.writeVarInt(r.spots.size());
            r.spots.forEach(s -> s.write(buf));
        }, buf -> {
            int n = buf.readVarInt();
            List<PatternSpot> spots = new ArrayList<>(n);
            for (int i = 0; i < n; i++)
                spots.add(PatternSpot.read(buf));
            return new Reply(spots);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Reply r, IPayloadContext context) {
            context.enqueueWork(() -> com.lumina.twinstar.client.PatternSiteClient.show(r.spots));
        }
    }
}
