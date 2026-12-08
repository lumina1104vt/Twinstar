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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Where the patterns that make an item are kept: the crafting status screen asks (a double click on an item), the server answers
 * with the blocks of the network behind the open AE2 menu that hold such patterns, and the client lights them up.
 */
public final class PatternSitePackets {
    private PatternSitePackets() {
    }

    /** Most blocks sent back. */
    private static final int MAX_SPOTS = 64;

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
                List<PatternSpot> spots = service.patternSpotsOf(r.key);
                if (spots.size() > MAX_SPOTS)
                    spots = new ArrayList<>(spots.subList(0, MAX_SPOTS));
                TwinNet.toPlayer(player, new Reply(spots));
            });
            ctx.setPacketHandled(true);
        }
    }

    public record Reply(List<PatternSpot> spots) {
        public void write(FriendlyByteBuf buf) {
            buf.writeVarInt(spots.size());
            spots.forEach(s -> s.write(buf));
        }

        public static Reply read(FriendlyByteBuf buf) {
            int n = buf.readVarInt();
            List<PatternSpot> spots = new ArrayList<>(n);
            for (int i = 0; i < n; i++)
                spots.add(PatternSpot.read(buf));
            return new Reply(spots);
        }

        public static void handle(Reply r, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> com.lumina.twinstar.client.PatternSiteClient.show(r.spots));
            ctx.setPacketHandled(true);
        }
    }
}
