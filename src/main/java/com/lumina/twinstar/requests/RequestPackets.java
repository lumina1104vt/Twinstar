package com.lumina.twinstar.requests;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.menu.AEBaseMenu;
import com.lumina.twinstar.TwinNet;
import com.lumina.twinstar.order.OrderFlow;
import com.lumina.twinstar.service.TwinStarService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The requests screen's traffic. The screen sits over an AE2 terminal: the server answers for the grid of that menu's host and for
 * no other. The client asks once a second while the screen is open, and an edit is answered with the new list at once.
 */
public final class RequestPackets {
    private RequestPackets() {
    }

    public static final int REFRESH = 0, PUT = 1, SET = 2, REMOVE = 3;

    /** Client to server: an edit (or none: {@link #REFRESH}), answered with the list. */
    public record Edit(int op, @Nullable AEKey key, int index, long target, long batch, boolean enabled) {
        public void write(FriendlyByteBuf buf) {
            buf.writeByte(op);
            buf.writeBoolean(key != null);
            if (key != null)
                AEKey.writeKey(buf, key);
            buf.writeVarInt(index);
            buf.writeVarLong(target);
            buf.writeVarLong(batch);
            buf.writeBoolean(enabled);
        }

        public static Edit read(FriendlyByteBuf buf) {
            int op = buf.readByte();
            AEKey key = buf.readBoolean() ? AEKey.readKey(buf) : null;
            return new Edit(op, key, buf.readVarInt(), buf.readVarLong(), buf.readVarLong(), buf.readBoolean());
        }

        public static void handle(Edit e, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> {
                ServerPlayer player = ctx.getSender();
                if (player == null || !(player.containerMenu instanceof AEBaseMenu menu) || !(menu.getTarget() instanceof IActionHost host))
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
                TwinNet.toPlayer(player, new Reply(hub, hub ? service.requests().infos(grid, now) : List.of()));
            });
            ctx.setPacketHandled(true);
        }
    }

    /** Server to client. */
    public record Reply(boolean hasHub, List<RequestBook.Info> infos) {
        public void write(FriendlyByteBuf buf) {
            buf.writeBoolean(hasHub);
            buf.writeVarInt(infos.size());
            for (RequestBook.Info i : infos) {
                AEKey.writeKey(buf, i.key());
                buf.writeVarLong(i.target());
                buf.writeVarLong(i.batch());
                buf.writeBoolean(i.enabled());
                buf.writeByte(i.state().ordinal());
                buf.writeVarLong(i.stock());
            }
        }

        public static Reply read(FriendlyByteBuf buf) {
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
        }

        public static void handle(Reply r, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> Cache.set(r));
            ctx.setPacketHandled(true);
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
            TwinNet.toServer(edit);
        }

        public static void refresh() {
            send(new Edit(REFRESH, null, 0, 0, 0, true));
        }
    }
}
