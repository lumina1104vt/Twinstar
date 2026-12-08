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
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The item locator's traffic: the client names an item, the server says which places of the network behind the open AE2 menu hold
 * it. Asked once per pick, never on a timer.
 */
public final class FinderPackets {
    private FinderPackets() {
    }

    /** Most places sent back: a network with more than this many holding one item shows the first of them. */
    private static final int MAX_HOLDERS = 256;

    public record Request(AEKey key) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Twinstar.MODID, "finder_request"));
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
                List<StorageHolder> holders = service.holdersOf(r.key);
                if (holders.size() > MAX_HOLDERS)
                    holders = new ArrayList<>(holders.subList(0, MAX_HOLDERS));
                PacketDistributor.sendToPlayer(player, new Reply(r.key, holders));
            });
        }
    }

    public record Reply(AEKey key, List<StorageHolder> holders) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Twinstar.MODID, "finder_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> STREAM_CODEC = StreamCodec.of((buf, r) -> {
            AEKey.writeKey(buf, r.key);
            buf.writeVarInt(r.holders.size());
            r.holders.forEach(h -> h.write(buf));
        }, buf -> {
            AEKey key = AEKey.readKey(buf);
            int n = buf.readVarInt();
            List<StorageHolder> holders = new ArrayList<>(n);
            for (int i = 0; i < n; i++)
                holders.add(StorageHolder.read(buf));
            return new Reply(key, holders);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Reply r, IPayloadContext context) {
            context.enqueueWork(() -> FinderCache.set(r));
        }
    }

    /** Client: the newest answer. */
    public static final class FinderCache {
        private static @Nullable Reply latest;
        private static int version;

        private FinderCache() {
        }

        static void set(Reply r) {
            latest = r;
            version++;
        }

        public static @Nullable Reply latest() {
            return latest;
        }

        public static int version() {
            return version;
        }

        public static void clear() {
            latest = null;
            version++;
        }

        public static void ask(AEKey key) {
            PacketDistributor.sendToServer(new Request(key));
        }
    }
}
