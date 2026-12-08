package com.lumina.twinstar.usage;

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
 * The disk finder's traffic: the client names an item, the server says which disks of the network behind the open AE2 menu hold it.
 * Asked once per pick, never on a timer.
 */
public final class FinderPackets {
    private FinderPackets() {
    }

    /** Most disks sent back: a network with more than this many holding one item shows the first of them. */
    private static final int MAX_HOLDERS = 256;

    public record Request(AEKey key) {
        public void write(FriendlyByteBuf buf) {
            AEKey.writeKey(buf, key);
        }

        public static Request read(FriendlyByteBuf buf) {
            return new Request(AEKey.readKey(buf));
        }

        public static void handle(Request r, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> {
                ServerPlayer player = ctx.getSender();
                if (player == null || !(player.containerMenu instanceof AEBaseMenu menu) || !(menu.getTarget() instanceof IActionHost host))
                    return;
                IGrid grid = OrderFlow.gridOf(host);
                if (grid == null || !(grid.getService(com.lumina.twinstar.api.ITwinStarService.class) instanceof TwinStarService service))
                    return;
                List<StorageHolder> holders = service.holdersOf(r.key);
                if (holders.size() > MAX_HOLDERS)
                    holders = new ArrayList<>(holders.subList(0, MAX_HOLDERS));
                TwinNet.toPlayer(player, new Reply(r.key, holders));
            });
            ctx.setPacketHandled(true);
        }
    }

    public record Reply(AEKey key, List<StorageHolder> holders) {
        public void write(FriendlyByteBuf buf) {
            AEKey.writeKey(buf, key);
            buf.writeVarInt(holders.size());
            holders.forEach(h -> h.write(buf));
        }

        public static Reply read(FriendlyByteBuf buf) {
            AEKey key = AEKey.readKey(buf);
            int n = buf.readVarInt();
            List<StorageHolder> holders = new ArrayList<>(n);
            for (int i = 0; i < n; i++)
                holders.add(StorageHolder.read(buf));
            return new Reply(key, holders);
        }

        public static void handle(Reply r, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> FinderCache.set(r));
            ctx.setPacketHandled(true);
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
            TwinNet.toServer(new Request(key));
        }
    }
}
