package com.lumina.twinstar.client;

import appeng.api.stacks.AEKey;
import appeng.client.gui.StackWithBounds;
import appeng.client.gui.me.crafting.CraftingCPUScreen;
import com.lumina.twinstar.TwinNet;
import com.lumina.twinstar.Twinstar;
import com.lumina.twinstar.usage.PatternSitePackets;
import com.lumina.twinstar.usage.PatternSpot;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;

/**
 * Double click an item in the crafting status screen (the terminal's, or a CPU block's): the blocks that hold the patterns making it
 * are lit up in the world, and the nearest named above the hotbar.
 */
@Mod.EventBusSubscriber(modid = Twinstar.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class PatternSiteClient {
    /** most blocks lit at once */
    private static final int MAX_LIT = 16;
    private static final long DOUBLE_CLICK_MS = 400;

    private static @Nullable AEKey lastKey;
    private static long lastClickMs;

    private PatternSiteClient() {
    }

    @SubscribeEvent
    static void clicked(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 0 || !(event.getScreen() instanceof CraftingCPUScreen<?> screen))
            return;
        StackWithBounds hit = screen.getStackUnderMouse(event.getMouseX(), event.getMouseY());
        if (hit == null || hit.stack() == null)
            return;
        AEKey key = hit.stack().what();
        long now = System.currentTimeMillis();
        boolean second = key.equals(lastKey) && now - lastClickMs <= DOUBLE_CLICK_MS;
        lastKey = second ? null : key;
        lastClickMs = now;
        if (second)
            TwinNet.toServer(new PatternSitePackets.Request(key));
    }

    /** The server's answer: light the blocks up (those in this dimension that are loaded) and say where the nearest is. */
    public static void show(List<PatternSpot> spots) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null)
            return;
        if (spots.isEmpty()) {
            mc.gui.setOverlayMessage(Component.translatable("gui.twinstar.pattern_sites.none"), false);
            return;
        }
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        List<PatternSpot> here = spots.stream()
                .filter(s -> s.at().dimension().equals(mc.level.dimension()) && mc.level.isLoaded(s.at().pos()))
                .sorted(Comparator.comparingDouble(s -> Vec3.atCenterOf(s.at().pos()).distanceToSqr(eye)))
                .toList();
        if (here.isEmpty()) {
            mc.gui.setOverlayMessage(Component.translatable("gui.twinstar.pattern_sites.elsewhere", spots.size()), false);
            return;
        }
        if (MachineHighlight.available())
            for (PatternSpot s : here.stream().limit(MAX_LIT).toList()) {
                Vec3 d = eye.subtract(Vec3.atCenterOf(s.at().pos()));
                MachineHighlight.light(s.at().pos(), Direction.getNearest(d.x, d.y, d.z), null, null);
            }
        BlockPos p = here.get(0).at().pos();
        mc.gui.setOverlayMessage(Component.translatable("gui.twinstar.pattern_sites.found", here.size(),
                here.get(0).name(), p.getX() + ", " + p.getY() + ", " + p.getZ()), false);
    }
}
