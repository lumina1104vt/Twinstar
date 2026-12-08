package com.lumina.twinstar.requests;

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
 * The requests screen's traffic. The screen sits over an AE2 terminal: the server answers for the grid of that menu's host and for
 * no other. The client asks once a second while the screen is open, and an edit is answered with the new list at once.
 */
public final class RequestPackets {
    private RequestPackets() {
    }

    public static final int REFRESH = 0, PUT = 1, SET = 2, REMOVE = 3;

    /** Client to server: an edit (or none: {@link #REFRESH}), answered with the list. */
    public record Edit(int op, @Nullable AEKey key, int index, long target, long batch, boolean enabled) implements CustomPacketPayload {
        public static final Type<Edit> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Twinstar.MODID, "request_edit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Edit> STREAM_CODEC = StreamCodec.of((buf, e) -> {
            buf.writeByte(e.op);
            buf.writeBoolean(e.key != null);
            if (e.key != null)
                AEKey.writeKey(buf, e.key);
            buf.writeVarInt(e.index);
            buf.writeVarLong(e.target);
            buf.writeVarLong(e.batch);
            buf.writeBoolean(e.enabled);
        }, buf -> {
            int op = buf.readByte();
            AEKey key = buf.readBoolean() ? AEKey.readKey(buf) : null;
            return new Edit(op, key, buf.readVarInt(), buf.readVarLong(), buf.readVarLong(), buf.readBoolean());
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Edit e, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || !(player.containerMenu instanceof AEBaseMenu menu)
                        || !(menu.getTarget() instanceof IActionHost host))
                    return;
                IGrid grid = OrderFlow.gridOf(host);
                if (grid == null || !(grid.getService(com.lumina.twinstar.api.ITwinStarService.class) instanceof TwinStarService service))
                    return;
                boolean hub = service.hasHub();
                if (hub) {
                    RequestBook book = service.requests();
                    switch (e.op) {
                        case PUT -> {
                            if (e.key != null)
                                book.put(e.key, e.target, e.batch);
                        }
                        case SET -> book.set(e.index, e.target, e.batch, e.enabled);
                        case REMOVE -> book.remove(e.index);
                        default -> {
                        }
                    }
                }
                long now = player.serverLevel().getGameTime();
                PacketDistributor.sendToPlayer(player, new Reply(hub, hub ? service.requests().infos(grid, now) : List.of()));
            });
        }
    }

    /** Server to client. */
    public record Reply(boolean hasHub, List<RequestBook.Info> infos) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Twinstar.MODID, "request_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> STREAM_CODEC = StreamCodec.of((buf, r) -> {
            buf.writeBoolean(r.hasHub);
            buf.writeVarInt(r.infos.size());
            for (RequestBook.Info i : r.infos) {
                AEKey.writeKey(buf, i.key());
                buf.writeVarLong(i.target());
                buf.writeVarLong(i.batch());
                buf.writeBoolean(i.enabled());
                buf.writeByte(i.state().ordinal());
                buf.writeVarLong(i.stock());
            }
        }, buf -> {
            boolean hub = buf.readBoolean();
            int n = buf.readVarInt();
            List<RequestBook.Info> infos = new ArrayList<>(n);
            for (int k = 0; k < n; k++) {
                AEKey key = AEKey.readKey(buf);
                long target = buf.readVarLong(), batch = buf.readVarLong();
                boolean on = buf.readBoolean();
                RequestBook.State state = RequestBook.State.values()[Math.min(buf.readByte(), RequestBook.State.values().length - 1)];
                long stock = buf.readVarLong();
                if (key != null)
                    infos.add(new RequestBook.Info(key, target, batch, on, state, stock));
            }
            return new Reply(hub, infos);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Reply r, IPayloadContext context) {
            context.enqueueWork(() -> Cache.set(r));
        }
    }

    /** Client: the newest answer. */
    public static final class Cache {
        private static @Nullable Reply latest;
        private static int version;

        private Cache() {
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

        public static void send(Edit edit) {
            PacketDistributor.sendToServer(edit);
        }

        public static void refresh() {
            send(new Edit(REFRESH, null, 0, 0, 0, true));
        }
    }
}
