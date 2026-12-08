package com.lumina.twinstar.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import com.lumina.twinstar.client.ui.PanelWidgets;
import com.lumina.twinstar.client.ui.PixelIcon;
import com.lumina.twinstar.client.ui.Scroller;
import com.lumina.twinstar.usage.FinderPackets;
import com.lumina.twinstar.usage.StorageHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Where an item is kept. Left: the items the terminal underneath lists, narrowed by the search. Right: every place of the network
 * that holds the picked one, the ones that never run out first, then the fullest. A second click on a place lights it up in the
 * world. Asks the server once per pick (and again on the button). The two kinds differ in shape, not only in colour.
 */
public class FinderScreen extends NetworkPanelScreen {
    private static final int ROW_H = 18, PLACE_H = 26;
    /** 7x7: a disk, and a block read from outside */
    private static final String[] DISK = {".####..", ".#####.", ".#...#.", ".#...#.", ".#####.", ".###.#.", ".#####."};
    private static final String[] EXTERNAL = {".......", "#######", "#.....#", "#######", "#..#..#", "#.....#", "#######"};
    private static final String[] DONE_MARK = {".......", "......#", ".....#.", "#...#..", "##.#...", ".##....", "..#...."};
    private static final String[] WARN_MARK = {"...#...", "...#...", "...#...", "...#...", "...#...", ".......", "...#..."};

    private final EditBox search;
    private final Scroller itemBar = new Scroller(), placeBar = new Scroller();
    private List<AEKey> shown;
    private @Nullable AEKey picked;
    private int seenVersion;
    private @Nullable List<StorageHolder> holders;
    private BigInteger total = BigInteger.ZERO;
    private boolean anyEndless;
    private @Nullable StorageHolder lastPick;
    private long lastPickMs;
    private @Nullable Component notice;
    private boolean noticeOk;

    public FinderScreen(Supplier<Screen> back, Map<AEKey, Long> stored) {
        super(Component.translatable("gui.twinstar.finder.title"), back, stored);
        FinderPackets.FinderCache.clear();
        this.seenVersion = FinderPackets.FinderCache.version();
        this.search = new EditBox(Minecraft.getInstance().font, 0, 0, 150, 10, Component.translatable("gui.twinstar.finder.search"));
        search.setMaxLength(48);
        search.setBordered(false);
        search.setResponder(t -> refilter());
        this.shown = all;
    }

    public static void open(Supplier<Screen> back, Map<AEKey, Long> stored) {
        Minecraft.getInstance().setScreen(new FinderScreen(back, stored));
    }

    @Override
    boolean isStockPage() {
        return false;
    }

    private void refilter() {
        shown = matching(search.getValue());
        itemBar.reset();
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(search);
        setInitialFocus(search);
    }

    private void ask(AEKey key) {
        picked = key;
        holders = null;
        lastPick = null;
        notice = null;
        FinderPackets.FinderCache.ask(key);
    }

    @Override
    public void tick() {
        int v = FinderPackets.FinderCache.version();
        if (v == seenVersion)
            return;
        seenVersion = v;
        FinderPackets.Reply r = FinderPackets.FinderCache.latest();
        if (r == null || !r.key().equals(picked)) {
            holders = null;
            return;
        }
        List<StorageHolder> sorted = new ArrayList<>(r.holders());
        // the fullest first; the ones that never run out before them
        sorted.sort(Comparator.comparing(StorageHolder::endless).reversed().thenComparing(StorageHolder::amount, Comparator.reverseOrder()));
        holders = sorted;
        total = sorted.stream().filter(h -> !h.endless()).map(StorageHolder::amount).reduce(BigInteger.ZERO, BigInteger::add);
        anyEndless = sorted.stream().anyMatch(StorageHolder::endless);
        placeBar.reset();
    }

    private int split() {
        return Math.max(130, pw * 36 / 100);
    }

    @Override
    void drawPage(GuiGraphics g, int mx, int my) {
        drawItems(g, mx, my);
        drawPlaces(g, mx, my);
    }

    private void drawItems(GuiGraphics g, int mx, int my) {
        int sx = split(), top = HEAD + TOOL, viewH = ph - top, right = sx - 6;
        g.fill(0, HEAD, sx, top, PANEL);
        g.fill(0, top - 1, sx, top, LINE);
        PanelWidgets.field(g, 5, HEAD + 4, sx - 10, 14, search.isFocused());
        search.setX(ox + 9);
        search.setY(oy + HEAD + 7);
        search.setWidth(sx - 18);
        g.fill(0, top, sx, ph, INSET);
        itemBar.clamp(shown.size() * ROW_H, viewH);
        scissor(g, 0, top, right, ph);
        for (int i = 0; i < shown.size(); i++) {
            int y = top + i * ROW_H - itemBar.offset;
            if (y + ROW_H < top || y > ph)
                continue;
            AEKey key = shown.get(i);
            int cy = Math.max(y, top), ch = Math.min(y + ROW_H, ph) - cy;
            boolean selected = key.equals(picked);
            if (selected || inside(mx, my, 0, cy, right, ch))
                g.fill(0, y, right, y + ROW_H - 1, selected ? ROW_SELECTED : ROW_HOT);
            if (selected)
                g.fill(0, y, 2, y + ROW_H - 1, ACCENT);
            g.fill(0, y + ROW_H - 1, right, y + ROW_H, LINE_SOFT);
            AEKeyRendering.drawInGui(minecraft, g, 5, y + 1, key);
            String amount = key.formatAmount(stored.getOrDefault(key, 0L), AmountFormat.SLOT);
            int ax = right - 4 - font.width(amount);
            text(g, name(key), 25, y + 5, TEXT, ax - 29);
            g.drawString(font, amount, ax, y + 5, DIM, false);
            click(0, cy, right, ch, () -> ask(key));
        }
        g.disableScissor();
        itemBar.drawBar(g, sx - 5, top, 4, viewH, shown.size() * ROW_H, viewH);
        if (shown.isEmpty())
            centred(g, Component.translatable("gui.twinstar.finder.no_items"), 0, top + 14, sx, DIM);
    }

    private static Component typeName(boolean disk) {
        return Component.translatable(disk ? "gui.twinstar.finder.type.disk" : "gui.twinstar.finder.type.external");
    }

    private void legend(GuiGraphics g, int x, int y, boolean disk) {
        PixelIcon.draw(g, disk ? DISK : EXTERNAL, x, y, disk ? ACCENT : BLUE);
        g.drawString(font, typeName(disk), x + 10, y, DIM, false);
    }

    private void drawPlaces(GuiGraphics g, int mx, int my) {
        int sx = split(), w = pw - sx, x = sx + 1;
        g.fill(sx, HEAD, pw, ph, PANEL);
        g.fill(sx, HEAD, x, ph, LINE);
        if (picked == null) {
            int y = centred(g, Component.translatable("gui.twinstar.finder.empty.title"), sx, HEAD + 30, w, TEXT);
            y = centred(g, Component.translatable("gui.twinstar.finder.pick"), sx, y + 4, w, DIM) + 10;
            legend(g, sx + w / 2 - 30, y, true);
            legend(g, sx + w / 2 - 30, y + 11, false);
            return;
        }
        if (holders == null) {
            loader(g, sx + w / 2, ph / 2 - 14);
            centred(g, Component.translatable("gui.twinstar.finder.waiting"), sx, ph / 2, w, TEXT);
            return;
        }
        // the item, how many places and how much in all, and asking again
        AEKeyRendering.drawInGui(minecraft, g, x + 5, HEAD + 5, picked);
        Component again = Component.translatable("gui.twinstar.finder.refresh");
        int bw = font.width(again) + 10;
        button(g, mx, my, pw - bw - 5, HEAD + 6, bw, again, true, () -> ask(picked));
        int room = pw - bw - 10 - (x + 25);
        text(g, name(picked), x + 25, HEAD + 4, TEXT, room);
        String sum = Component.translatable("gui.twinstar.finder.summary", holders.size(),
                NumberFormat.getIntegerInstance().format(total) + (anyEndless ? " + ∞" : "")).getString();
        text(g, sum, x + 25, HEAD + 15, DIM, room);
        int y = HEAD + 27;
        g.fill(x, y - 1, pw, y, LINE);
        if (holders.isEmpty()) {
            g.fill(x, y, pw, ph, INSET);
            centred(g, Component.translatable("gui.twinstar.finder.none"), sx, y + 30, w, TEXT);
            return;
        }
        // what a second click does, and what the two marks mean
        g.fill(x, y, pw, y + 13, WINDOW);
        int lx = pw - 5;
        for (boolean disk : new boolean[]{false, true}) {
            lx -= 10 + font.width(typeName(disk));
            legend(g, lx, y + 3, disk);
            lx -= 8;
        }
        text(g, Component.translatable("gui.twinstar.finder.light.tip").getString(), x + 5, y + 3, DIM, lx - x - 5);
        if (inside(mx, my, x, y, w, 13))
            tip = List.of(Component.translatable("gui.twinstar.finder.light.tip"));
        y += 13;
        if (notice != null) {
            int color = noticeOk ? BLUE : ORANGE;
            g.fill(x, y, pw, y + 15, noticeOk ? BLUE_BG : ORANGE_BG);
            g.fill(x, y + 14, pw, y + 15, color);
            PixelIcon.draw(g, noticeOk ? DONE_MARK : WARN_MARK, x + 5, y + 4, color);
            text(g, notice.getString(), x + 16, y + 4, color, w - 36);
            g.drawString(font, "×", pw - 11, y + 3, color, false);
            if (inside(mx, my, x, y, w - 16, 14))
                tip = List.of(notice);
            click(pw - 15, y, 14, 14, () -> notice = null);
            y += 15;
        }
        drawRows(g, mx, my, x, y);
    }

    private void drawRows(GuiGraphics g, int mx, int my, int x, int top) {
        int viewH = ph - top, right = pw - 6;
        g.fill(x, top, pw, ph, INSET);
        placeBar.clamp(holders.size() * PLACE_H, viewH);
        scissor(g, x, top, right, ph);
        for (int i = 0; i < holders.size(); i++) {
            int y = top + i * PLACE_H - placeBar.offset;
            if (y + PLACE_H < top || y > ph)
                continue;
            StorageHolder h = holders.get(i);
            int cy = Math.max(y, top), ch = Math.min(y + PLACE_H, ph) - cy;
            boolean hot = inside(mx, my, x, cy, right - x, ch);
            if (h == lastPick || hot)
                g.fill(x, y, right, y + PLACE_H - 1, h == lastPick ? ROW_SELECTED : ROW_HOT);
            if (h.endless() || h == lastPick)
                g.fill(x, y, x + 2, y + PLACE_H - 1, h.endless() ? ORANGE : ACCENT);
            g.fill(x, y + PLACE_H - 1, right, y + PLACE_H, LINE_SOFT);
            boolean external = h.kind() == StorageHolder.EXTERNAL;
            PixelIcon.draw(g, external ? EXTERNAL : DISK, x + 6, y + 9, external ? BLUE : ACCENT);
            String amount = h.endless() ? Component.translatable("gui.twinstar.finder.endless").getString()
                    : NumberFormat.getIntegerInstance().format(h.amount());
            int ax = right - 4 - font.width(amount);
            g.drawString(font, amount, ax, y + 9, h.endless() ? ORANGE : TEXT, false);
            text(g, h.name().getString(), x + 18, y + 4, TEXT, ax - x - 24);
            text(g, where(h), x + 18, y + 15, DIM, ax - x - 24);
            if (hot)
                tip = List.of(h.name(), Component.translatable(external ? "gui.twinstar.finder.kind.external" : "gui.twinstar.finder.kind.disk")
                        .withStyle(s -> s.withColor(DIM)), Component.literal(where(h)).withStyle(s -> s.withColor(DIM)));
            click(x, cy, right - x, ch, () -> pickPlace(h));
        }
        g.disableScissor();
        placeBar.drawBar(g, pw - 5, top, 4, viewH, holders.size() * PLACE_H, viewH);
    }

    private static String where(StorageHolder h) {
        if (h.at() == null)
            return "?";
        BlockPos p = h.at().pos();
        String path = h.at().dimension().location().getPath();
        String dim = switch (path) {
            case "overworld", "the_nether", "the_end" -> Component.translatable("gui.twinstar.finder.dim." + path).getString();
            default -> path;
        };
        return p.getX() + ", " + p.getY() + ", " + p.getZ() + " · " + dim;
    }

    /** A click on a place; a second one at once lights it up in the world. */
    private void pickPlace(StorageHolder h) {
        long now = System.currentTimeMillis();
        boolean second = h == lastPick && now - lastPickMs <= 350;
        lastPick = h;
        lastPickMs = now;
        if (second)
            light(h);
    }

    private void light(StorageHolder h) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || h.at() == null || !MachineHighlight.available())
            return;
        if (!h.at().dimension().equals(mc.level.dimension())) {
            say("gui.twinstar.usage.light.other_dimension", false);
            return;
        }
        if (!mc.level.isLoaded(h.at().pos())) {
            say("gui.twinstar.usage.light.unloaded", false);
            return;
        }
        // the side that faces the player, so the marked face is the one that can be seen
        Vec3 d = mc.gameRenderer.getMainCamera().getPosition().subtract(Vec3.atCenterOf(h.at().pos()));
        MachineHighlight.light(h.at().pos(), Direction.getNearest(d.x, d.y, d.z), null, null);
        say("gui.twinstar.usage.light.done", true);
    }

    private void say(String key, boolean ok) {
        notice = Component.translatable(key);
        noticeOk = ok;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double mx = mouseX - ox, my = mouseY - oy;
        if (itemBar.press(mx, my) || placeBar.press(mx, my))
            return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        return itemBar.drag(my - oy) || placeBar.drag(my - oy) || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        boolean held = itemBar.release() | placeBar.release();
        return held || super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double delta) {
        if (mouseX - ox < split())
            return itemBar.wheel(delta, shown.size() * ROW_H, ph - HEAD - TOOL, ROW_H * 3);
        int top = HEAD + 40 + (notice != null ? 15 : 0);
        return holders != null && placeBar.wheel(delta, holders.size() * PLACE_H, ph - top, PLACE_H);
    }
}
