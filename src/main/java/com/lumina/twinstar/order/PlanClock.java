package com.lumina.twinstar.order;

import com.lumina.twinstar.Twinstar;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the player actually waits for a plan (client side): from the press that asked for it until it is on the screen. The server
 * sends how long its own steps took ({@link PlanView#stages()}); the rest is the connection and the screen.
 */
public final class PlanClock {
    /** the server's steps, in the order of {@link PlanView#stages()} */
    private static final String[] STAGES = {"read", "queue", "prepare", "plan", "tick", "tree"};
    /** a press older than this led to no plan */
    private static final long STALE = 60_000_000_000L;

    private static long pressed, arrived, waited, screen;
    private static @Nullable PlanView arrivedView, timed;

    private PlanClock() {
    }

    public static void pressed() {
        pressed = System.nanoTime();
    }

    public static void arrived(PlanView view) {
        arrived = System.nanoTime();
        arrivedView = view;
    }

    /** The plan has been drawn: true the first time, when the numbers are new. */
    public static boolean drawn(PlanView view) {
        if (view != arrivedView || view == timed)
            return false;
        long now = System.nanoTime();
        screen = now - arrived;
        waited = pressed != 0 && now - pressed < STALE ? now - pressed : 0;
        pressed = 0;
        timed = view;
        Twinstar.LOGGER.info("[雙星] plan wait {}: server {} (read {}, queue {}, prepare {}, plan {}, tick {}, tree {}), screen {}",
                ms(waited), ms(view.planNanos()), ms(view.stages()[0]), ms(view.stages()[1]), ms(view.stages()[2]),
                ms(view.stages()[3]), ms(view.stages()[4]), ms(view.stages()[5]), ms(screen));
        return true;
    }

    /** The line of the summary: the whole wait once it is known. */
    public static Component line(PlanView view) {
        return view == timed && waited > 0 ? Component.translatable("gui.twinstar.plan.wait", ms(waited))
                : Component.translatable("gui.twinstar.plan.time", ms(view.planNanos()));
    }

    /** The steps, for the summary's tooltip. */
    public static List<Component> steps(PlanView view) {
        List<Component> lines = new ArrayList<>();
        for (int i = 0; i < STAGES.length; i++)
            lines.add(Component.translatable("gui.twinstar.plan.stage." + STAGES[i], ms(view.stages()[i])));
        if (view == timed) {
            // what neither side measured is the way there and back
            if (waited > 0)
                lines.add(Component.translatable("gui.twinstar.plan.stage.network",
                        ms(Math.max(0, waited - view.planNanos() - view.stages()[5] - screen))));
            lines.add(Component.translatable("gui.twinstar.plan.stage.screen", ms(screen)));
        }
        return lines;
    }

    private static String ms(long nanos) {
        double millis = nanos / 1e6;
        return millis >= 1000 ? String.format(Locale.ROOT, "%.2f s", millis / 1000) : String.format(Locale.ROOT, "%.1f ms", millis);
    }
}
