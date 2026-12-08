package com.lumina.twinstar.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import com.lumina.twinstar.client.hover.KeyHit;
import com.lumina.twinstar.client.hover.KeyHits;
import com.lumina.twinstar.client.hover.KeyHover;
import com.lumina.twinstar.client.ui.PanelPlacement;
import com.lumina.twinstar.client.ui.PixelIcon;
import com.lumina.twinstar.client.ui.UiKit;
import com.lumina.twinstar.usage.UsagePackets;
import com.lumina.twinstar.usage.UsageSnapshot;
import com.lumina.twinstar.usage.UsageStore;
import com.lumina.corelib.util.BigAmountFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.function.Supplier;

/**
 * What the machines of the network used up lately (items and fluids): a list of machines (or of interfaces with their machines)
 * on the left, the machine picked on the right with every material in the three windows. The server answers for the grid of the
 * AE2 menu that is open underneath; the screen asks every two seconds while it is open and never otherwise.
 */
public class UsageScreen extends Screen implements KeyHover {
    private static final int ASK_EVERY_TICKS = 40;
    private static final int BG = 0xFF07070C, PANEL = 0xF0100F1A, PANEL_LINE = 0xFF3A3458, ROW = 0xFF14121F, ROW_HOT = 0xFF1E1B30,
            ROW_SELECTED = 0xFF2A2446, HEADER = 0xFF1B1830, BUTTON = 0xFF1E1C2C, BUTTON_LINE = 0xFF4E4474, BUTTON_HOT = 0xFFA082F0,
            BUTTON_ON = 0xFF3A3070, TEXT = 0xFFDEDEEA, DIM = 0xFF9894B4, ACCENT = 0xFFB4A6FF, STOCK = 0xFFFFB45A, HUB = 0xFF78B4FF,
            PROVIDER = 0xFF5ADCC8, EXPORT = 0xFFE6E678, INTERFACE = 0xFFD08CFF, SENDER = 0xFFB0B0B8;

    /** 8x8 bars: the button that opens this screen */
    private static final String[] ICON = {
            "......#.",
            "......#.",
            "..#...#.",
            "..#.#.#.",
            "#.#.#.#.",
            "#.#.#.#.",
            "########",
            "........"};
    private static final String[] ARROW_UP = {"..#..", ".###.", "#####"};
    private static final String[] ARROW_DOWN = {"#####", ".###.", "..#.."};
    private static final String[] CROSS = {"#...#", ".#.#.", "..#..", ".#.#.", "#...#"};
    private static final String[] ARROW_RIGHT = {"#..", "##.", "###", "##.", "#.."};
    private static final String[] ARROW_LEFT = {"..#", ".##", "###", ".##", "..#"};

    // what the player chose last stays for the next time the screen opens
    private static int window = 1;
    private static boolean byInterface;
    private static final java.util.Set<Object> OPEN_ITEMS = new java.util.HashSet<>();
    private static UsageOrder.Sort sort = UsageOrder.Sort.AMOUNT;
    private static boolean ascending;
    /** machines that used nothing in the window are hidden unless this is on */
    private static boolean showIdle;

    private final Supplier<Screen> back;
    /** null when opened from a screen that has no terminal under it: then there are no other pages */
    private final @Nullable TerminalTabs tabs;
    private final EditBox search;
    private final KeyHits hits = new KeyHits();
    private final List<Click> clicks = new ArrayList<>();
    private int ticks, seenVersion = -1;
    private @Nullable UsageSnapshot snapshot;
    private @Nullable UsageOrder<UsageSnapshot.Machine, UsageSnapshot.Row> model;
    private boolean dirty = true;
    private @Nullable String selected;
    /** the row picked last and when (a second pick of it within the double click time lights the machine up in the world) */
    private @Nullable String lastPick;
    private long lastPickMs;
    private @Nullable Component notice;
    private long noticeUntilMs;
    private final UiKit.Scroller listBar = new UiKit.Scroller(), detailBar = new UiKit.Scroller();
    private int listHeight, detailHeight;
    private int listX, listY, listW, listH, detailX, detailY, detailW, detailH;

    private record Click(int x, int y, int w, int h, Runnable action) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    UsageScreen(Supplier<Screen> back, @Nullable TerminalTabs tabs) {
        super(Component.translatable("gui.twinstar.usage.title"));
        this.back = back;
        this.tabs = tabs;
        UsagePackets.UsageCache.clear();
        UsagePackets.UsageCache.ask();
        this.search = new EditBox(Minecraft.getInstance().font, 0, 0, 120, 12, Component.translatable("gui.twinstar.usage.search"));
        search.setBordered(false);
        search.setMaxLength(48);
        search.setResponder(t -> {
            dirty = true;
            listBar.offset = 0;
        });
    }

    /** Opens the screen from the screen now open, coming back to {@code back}. */
    public static void open(Supplier<Screen> back) {
        Minecraft.getInstance().setScreen(new UsageScreen(back, null));
    }

    /** A 16x16 button for other screens' toolbars that opens this one. */
    public static Button button(int x, int y, Runnable onPress) {
        Button b = new Button(x, y, 16, 16, Component.translatable("gui.twinstar.usage.open"), btn -> onPress.run(),
                supplier -> supplier.get()) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                // AE2's toolbar background lies at z 1: above it, like AE2's own icons
                g.pose().pushPose();
                g.pose().translate(0, 0, 10);
                g.fill(getX(), getY(), getX() + width, getY() + height, isHoveredOrFocused() ? 0xFFA082F0 : 0xFF4E4474);
                g.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1, isHoveredOrFocused() ? 0xFF2C2642 : 0xFF1E1C2C);
                PixelIcon.draw(g, ICON, getX() + 4, getY() + 4, 0xFFDEDEEA);
                g.pose().popPose();
            }
        };
        b.setTooltip(Tooltip.create(Component.translatable("gui.twinstar.usage.open.tooltip")));
        return b;
    }

    @Override
    public @Nullable KeyHit keyAt(double mouseX, double mouseY) {
        return hits.at(mouseX - ox, mouseY - oy);
    }

    @Override
    public void tick() {
        if (ticks++ % ASK_EVERY_TICKS == 0)
            UsagePackets.UsageCache.ask();
        int v = UsagePackets.UsageCache.version();
        if (v != seenVersion) {
            seenVersion = v;
            snapshot = UsagePackets.UsageCache.latest();
            dirty = true;
        }
    }

    private void rebuild() {
        dirty = false;
        UsageSnapshot s = snapshot;
        model = s == null || !s.allowed() ? null : UsageModel.build(s, window, false, sort, ascending, search.getValue(), !showIdle);
        if (selected != null && (model == null || model.find(selected) == null))
            selected = null;
    }

    // ───────────────────────────── drawing ─────────────────────────────

    @Override
    public void renderBackground(GuiGraphics g) {
        g.fill(0, 0, width, height, BG);
    }

    private void renderPanel(GuiGraphics g, int mx, int my, float partialTick) {
        renderBackground(g);
        if (dirty)
            rebuild();
        hits.clear();
        clicks.clear();
        List<Component> tooltip = null;
        var font = this.font;

        // title and search
        int searchW = Math.max(60, Math.min(130, width / 4));
        int sx = width - 8 - searchW;
        if (tabs == null) {
            g.drawString(font, title, 8, 7, TEXT, false);
        } else {
            TerminalTabs.draw(g, font, mx, my, TerminalTabs.Tab.USAGE, sx - 22);
            var over = TerminalTabs.at(font, mx, my, sx - 22);
            if (over != null && over != TerminalTabs.Tab.USAGE)
                clicks.add(new Click(mx, my, 1, 1, () -> tabs.open(over)));
        }
        search.setX(sx + 4);
        search.setY(7);
        search.setWidth(searchW - 8);
        g.fill(sx, 4, sx + searchW, 19, search.isFocused() ? BUTTON_HOT : PANEL_LINE);
        g.fill(sx + 1, 5, sx + searchW - 1, 18, 0xFF040408);
        search.render(g, mx, my, partialTick);
        if (search.getValue().isEmpty() && !search.isFocused())
            g.drawString(font, Component.translatable("gui.twinstar.usage.search"), sx + 4, 8, 0xFF5C5878, false);

        // the button that turns the panel into a window (or back into the whole screen)
        int tx = sx - 18;
        boolean tOver = mx >= tx && mx < tx + 14 && my >= 4 && my < 18;
        g.fill(tx, 4, tx + 14, 18, tOver ? BUTTON_HOT : BUTTON_LINE);
        g.fill(tx + 1, 5, tx + 13, 17, BUTTON);
        PixelIcon.draw(g, windowed ? FULL_ICON : WINDOW_ICON, tx + 3, 7, TEXT);
        clicks.add(new Click(tx, 4, 14, 14, this::toggleWindow));
        if (tOver)
            tooltip = List.of(Component.translatable(windowed ? "gui.twinstar.usage.mode.full" : "gui.twinstar.usage.mode.window"));

        // controls: window, grouping, sorting (a row of their own; they wrap when the window is narrow)
        ctlX = 8;
        ctlY = 24;
        for (int w = 0; w < UsageSnapshot.WINDOWS; w++) {
            final int win = w;
            button(g, Component.translatable("gui.twinstar.usage.window." + w), window == w, mx, my, () -> {
                window = win;
                dirty = true;
            }, 0);
        }
        ctlX += 8;
        for (int k = 0; k < 2; k++) {
            final boolean iface = k == 1;
            button(g, Component.translatable(iface ? "gui.twinstar.usage.group.interface" : "gui.twinstar.usage.group.machine"),
                    byInterface == iface, mx, my, () -> {
                        byInterface = iface;
                        dirty = true;
                        listBar.offset = 0;
                    }, 0);
        }
        ctlX += 8;
        for (UsageOrder.Sort s : UsageOrder.Sort.values()) {
            boolean on = sort == s;
            Component label = Component.translatable("gui.twinstar.usage.sort." + s.name().toLowerCase(java.util.Locale.ROOT));
            int bx = ctlX, by = ctlY;
            int bw = button(g, label, on, mx, my, () -> {
                if (sort == s)
                    ascending = !ascending;
                else {
                    sort = s;
                    ascending = s == UsageOrder.Sort.NAME;
                }
                dirty = true;
            }, on ? 8 : 0);
            // the button may have wrapped to the next row: where it really is
            if (bx + bw > width - 8) {
                bx = 8;
                by += 16;
            }
            if (on)
                PixelIcon.draw(g, ascending ? ARROW_UP : ARROW_DOWN, bx + bw - 11, by + 6, TEXT);
            if (mx >= bx && mx < bx + bw && my >= by && my < by + 14)
                tooltip = List.of(Component.translatable("gui.twinstar.usage.sort.tooltip.amount"),
                        Component.translatable("gui.twinstar.usage.sort.tooltip.rate").withStyle(st -> st.withColor(DIM)),
                        Component.translatable("gui.twinstar.usage.sort.tooltip.name").withStyle(st -> st.withColor(DIM)));
        }

        // the idle machines: hidden unless asked for (what is hidden is counted on the button)
        UsageSnapshot snap = snapshot;
        if (snap != null && snap.allowed()) {
            ctlX += 8;
            int idle = UsageModel.idleCount(snap, window);
            if (showIdle || idle > 0)
                button(g, Component.translatable(showIdle ? "gui.twinstar.usage.idle_hide" : "gui.twinstar.usage.idle_show", idle), showIdle,
                        mx, my, () -> {
                            showIdle = !showIdle;
                            dirty = true;
                            listBar.offset = 0;
                        }, 0);
        }

        // body: the list over the whole width; a picked machine opens its panel on the right
        int top = ctlY + 18, bottom = height - 16;
        boolean detailOpen = selected != null && model != null && model.find(selected) != null;
        detailW = detailOpen ? Math.max(200, Math.min(300, width * 2 / 5)) : 0;
        listX = 6;
        listY = top;
        listW = detailOpen ? width - detailW - 18 : width - 12;
        listH = bottom - top;
        detailX = listX + listW + 6;
        detailY = top;
        detailH = listH;
        g.fill(listX - 1, listY - 1, listX + listW + 1, listY + listH + 1, PANEL_LINE);
        g.fill(listX, listY, listX + listW, listY + listH, PANEL);
        if (detailOpen) {
            g.fill(detailX - 1, detailY - 1, detailX + detailW + 1, detailY + detailH + 1, PANEL_LINE);
            g.fill(detailX, detailY, detailX + detailW, detailY + detailH, PANEL);
        }

        UsageSnapshot s = snapshot;
        if (s == null) {
            note(g, "gui.twinstar.usage.loading");
        }
        else if (!s.allowed()) {
            note(g, "gui.twinstar.usage.denied");
        }
        else if (model == null || model.lines().isEmpty()) {
            note(g, s.machines().isEmpty() ? "gui.twinstar.usage.empty"
                    : !showIdle && UsageModel.idleCount(s, window) == s.machines().size() ? "gui.twinstar.usage.all_idle"
                    : "gui.twinstar.usage.nomatch");
        }
        else {
            List<Component> t1 = itemList(g, mx, my);
            if (t1 != null)
                tooltip = t1;
        }
        List<Component> t2 = detail(g, mx, my);
        if (t2 != null && tooltip == null)
            tooltip = t2;

        // footer
        if (s != null && s.allowed()) {
            String foot = Component.translatable("gui.twinstar.usage.footer", Math.max(1, s.memory() / 1024)).getString();
            if (s.dropped() > 0)
                foot += "  " + Component.translatable("gui.twinstar.usage.dropped", s.dropped()).getString();
            if (notice != null && System.currentTimeMillis() < noticeUntilMs)
                g.drawString(font, font.plainSubstrByWidth(notice.getString(), width - 16), 8, height - 12, STOCK, false);
            else
                g.drawString(font, font.plainSubstrByWidth(foot, width - 16), 8, height - 12, DIM, false);
        }
        if (tooltip != null)
            g.renderComponentTooltip(font, tooltip, mx, my);
    }

    private void note(GuiGraphics g, String key) {
        var lines = font.split(Component.translatable(key), listW - 16);
        for (int i = 0; i < lines.size(); i++)
            g.drawString(font, lines.get(i), listX + 8, listY + 8 + i * 10, DIM, false);
    }

    private int ctlX, ctlY;

    /** A button of the text width plus padding at the next free place of the control rows; returns its width. */
    private int button(GuiGraphics g, Component text, boolean on, int mx, int my, Runnable action, int extra) {
        int w = font.width(text) + 12 + extra;
        if (ctlX + w > width - 8 && ctlX > 8) {
            ctlX = 8;
            ctlY += 16;
        }
        int x = ctlX, y = ctlY;
        boolean hot = mx >= x && mx < x + w && my >= y && my < y + 14;
        g.fill(x, y, x + w, y + 14, hot ? BUTTON_HOT : BUTTON_LINE);
        g.fill(x + 1, y + 1, x + w - 1, y + 13, on ? BUTTON_ON : BUTTON);
        g.drawString(font, text, x + 6, y + 3, on ? TEXT : DIM, false);
        clicks.add(new Click(x, y, w, 14, action));
        ctlX += w + 2;
        return w;
    }

    /** One use of an item: the machine and its row. */
    private record Use(UsageSnapshot.Machine machine, UsageSnapshot.Row row) {
    }

    /** A heading inside an opened item: the interface its machines below stand behind. */
    private record Head(UsageSnapshot.Machine first, int count) {
    }

    private static final int ITEM_H = 20, USE_H = 14, HEADER_H = 14;

    private static BigInteger[] zeros() {
        BigInteger[] z = new BigInteger[UsageSnapshot.WINDOWS];
        java.util.Arrays.fill(z, BigInteger.ZERO);
        return z;
    }

    /** For what only knows a long (the item tooltip): the sums stop at one. */
    private static long[] clamped(BigInteger[] sums) {
        long[] out = new long[sums.length];
        BigInteger max = BigInteger.valueOf(Long.MAX_VALUE);
        for (int i = 0; i < out.length; i++)
            out[i] = sums[i].min(max).longValue();
        return out;
    }

    /**
     * "384/min" for a sum over machines, which can pass a long: then it is worked out and written in big numbers. (Each machine's own
     * amount is kept as a long, so a sum is exact only while no machine is at that limit.)
     */
    private static String bigRateText(AEKey key, BigInteger total, long spanTicks) {
        if (total.bitLength() < 63)
            return UsageModel.rateText(key, total.longValue(), spanTicks);
        long span = Math.max(200, spanTicks);
        BigInteger perMinute = total.multiply(BigInteger.valueOf(1200)).divide(BigInteger.valueOf(span))
                .divide(BigInteger.valueOf(Math.max(1, key.getType().getAmountPerUnit())));
        return Component.translatable("gui.twinstar.usage.per_min", BigAmountFormat.unitForm(perMinute)).getString();
    }

    /** Which way material moves for a block of the list: out of the network (used up, sent on) or into it (brought in). */
    private record Group(boolean in, Map<AEKey, BigInteger[]> sums, Map<AEKey, List<Use>> uses, List<AEKey> order) {
    }

    /** An opened item of one of the two directions. */
    private record Open(boolean in, AEKey key) {
    }

    /**
     * The list in two blocks, as the machines were before: what the network gave out (used up by machines, sent on by buses and
     * providers) and what was brought into it. In each, every item once with what the whole network moved of it; opened, it shows
     * the machines, one under the other or under the interface each stands behind (the "by interface" button). The machine rows are
     * the same as before, so a pick shows the same panel and a second click lights the machine up.
     */
    private @Nullable List<Component> itemList(GuiGraphics g, int mx, int my) {
        var m = model;
        UsageSnapshot s = snapshot;
        if (m == null || s == null)
            return null;
        Group out = new Group(false, new LinkedHashMap<>(), new LinkedHashMap<>(), new ArrayList<>());
        Group in = new Group(true, new LinkedHashMap<>(), new LinkedHashMap<>(), new ArrayList<>());
        for (var line : m.lines()) {
            var e = line.machine();
            if (e == null)
                continue;
            Group group = UsageModel.isImporter(e.machine()) ? in : out;
            for (UsageSnapshot.Row r : e.rows()) {
                if (r.totals()[window] <= 0)
                    continue;
                BigInteger[] sum = group.sums().computeIfAbsent(r.key(), k -> zeros());
                for (int w = 0; w < UsageSnapshot.WINDOWS; w++)
                    sum[w] = sum[w].add(BigInteger.valueOf(r.totals()[w]));
                group.uses().computeIfAbsent(r.key(), k -> new ArrayList<>()).add(new Use(e.machine(), r));
            }
        }
        List<Group> groups = new ArrayList<>();
        for (Group group : List.of(out, in)) {
            group.order().addAll(group.sums().keySet());
            // the same direction flag as before: by name it starts ascending, by amount and rate the biggest first
            Comparator<AEKey> by = sort == UsageOrder.Sort.NAME
                    ? Comparator.comparing(k -> AEKeyRendering.getDisplayName(k).getString())
                    : Comparator.comparing(k -> group.sums().get(k)[window].divide(BigInteger.valueOf(Math.max(1, k.getType().getAmountPerUnit()))));
            group.order().sort(ascending ? by : by.reversed());
            if (!group.order().isEmpty())
                groups.add(group);
        }
        // what each opened item shows under it
        Map<Open, List<Object>> shownRows = new LinkedHashMap<>();
        int total = 0;
        for (Group group : groups) {
            total += HEADER_H;
            for (AEKey k : group.order()) {
                total += ITEM_H;
                Open id = new Open(group.in(), k);
                if (!OPEN_ITEMS.contains(id))
                    continue;
                List<Object> rows = new ArrayList<>();
                if (byInterface) {
                    Map<String, List<Use>> byIface = new LinkedHashMap<>();
                    for (Use u : group.uses().get(k))
                        byIface.computeIfAbsent(u.machine().ifaceId(), i -> new ArrayList<>()).add(u);
                    for (List<Use> part : byIface.values()) {
                        rows.add(new Head(part.get(0).machine(), part.size()));
                        rows.addAll(part);
                    }
                } else {
                    rows.addAll(group.uses().get(k));
                }
                shownRows.put(id, rows);
                total += rows.size() * USE_H;
            }
        }
        listHeight = total;
        listBar.offset = Math.max(0, Math.min(listBar.offset, total - listH));
        scissor(g, listX, listY, listX + listW, listY + listH);
        List<Component> tip = null;
        int y = listY - listBar.offset;
        for (Group group : groups) {
            // the block's heading: an arrow out of the network, or into it, and how many kinds
            if (y + HEADER_H > listY && y < listY + listH) {
                g.fill(listX, y, listX + listW, y + HEADER_H, HEADER);
                PixelIcon.draw(g, group.in() ? ARROW_LEFT : ARROW_RIGHT, listX + 5, y + 4, group.in() ? INTERFACE : STOCK);
                g.drawString(font, font.plainSubstrByWidth(Component.translatable(group.in() ? "gui.twinstar.usage.dir.in" : "gui.twinstar.usage.dir.out",
                        group.order().size()).getString(), listW - 20), listX + 14, y + 3, ACCENT, false);
            }
            y += HEADER_H;
            for (AEKey key : group.order()) {
                Open id = new Open(group.in(), key);
                boolean open = OPEN_ITEMS.contains(id);
                BigInteger[] sum = group.sums().get(key);
                if (y + ITEM_H > listY && y < listY + listH) {
                    boolean over = mx >= listX && mx < listX + listW && my >= y && my < y + ITEM_H - 1 && my >= listY && my < listY + listH;
                    g.fill(listX, y, listX + listW, y + ITEM_H - 1, over ? ROW_HOT : ROW);
                    PixelIcon.draw(g, open ? ARROW_DOWN : ARROW_RIGHT, listX + 5, open ? y + 8 : y + 7, ACCENT);
                    AEKeyRendering.drawInGui(Minecraft.getInstance(), g, listX + 14, y + 1, key);
                    hits.add(key, listX + 14, y + 1, 16, 16);
                    String rate = bigRateText(key, sum[window], s.spans()[window]);
                    String count = Component.translatable("gui.twinstar.usage.item_machines", group.uses().get(key).size()).getString();
                    g.drawString(font, font.plainSubstrByWidth(AEKeyRendering.getDisplayName(key).getString(),
                            listW - 34 - font.width(rate) - font.width(count) - 16), listX + 34, y + 6, TEXT, false);
                    g.drawString(font, count, listX + listW - 8 - font.width(rate) - 10 - font.width(count), y + 6, DIM, false);
                    g.drawString(font, rate, listX + listW - 8 - font.width(rate), y + 6, ACCENT, false);
                    int top = Math.max(y, listY), bottom = Math.min(y + ITEM_H - 1, listY + listH);
                    clicks.add(new Click(listX, top, listW, Math.max(0, bottom - top), () -> {
                        if (!OPEN_ITEMS.remove(id))
                            OPEN_ITEMS.add(id);
                    }));
                    if (over)
                        tip = itemTip(new UsageSnapshot.Row(key, clamped(sum)), s);
                }
                y += ITEM_H;
                if (!open)
                    continue;
                for (Object row : shownRows.get(id)) {
                    if (y + USE_H > listY && y < listY + listH) {
                        if (row instanceof Head h) {
                            int rx = listX + 14, rw = listW - 14;
                            g.fill(rx, y, rx + rw, y + USE_H - 1, HEADER);
                            Component head = h.first().side() == UsageStore.TRANSFER_SIDE
                                    ? Component.translatable(UsageModel.isImporter(h.first()) ? "gui.twinstar.usage.imports_head" : "gui.twinstar.usage.senders_head", h.count())
                                    : Component.translatable("gui.twinstar.usage.iface_head", UsageModel.ifaceTitle(h.first()), pos(h.first().ifacePos()), h.count());
                            g.drawString(font, font.plainSubstrByWidth(head.getString(), rw - 12), rx + 6, y + 3, ACCENT, false);
                        } else if (row instanceof Use u) {
                            int indent = byInterface ? 22 : 14;
                            int rx = listX + indent, rw = listW - indent;
                            boolean over = mx >= rx && mx < rx + rw && my >= y && my < y + USE_H - 1 && my >= listY && my < listY + listH;
                            boolean sel = u.machine().id().equals(selected);
                            g.fill(rx, y, rx + rw, y + USE_H - 1, sel ? ROW_SELECTED : over ? ROW_HOT : ROW);
                            if (sel)
                                g.fill(rx, y, rx + 2, y + USE_H - 1, ACCENT);
                            String rate = UsageModel.rateText(key, u.row().totals()[window], s.spans()[window]);
                            String where = pos(u.machine().pos());
                            int right = rx + rw - 6 - font.width(rate);
                            g.drawString(font, rate, right, y + 3, TEXT, false);
                            g.drawString(font, where, right - 8 - font.width(where), y + 3, DIM, false);
                            g.drawString(font, font.plainSubstrByWidth(u.machine().name().getString(), right - 8 - font.width(where) - rx - 14), rx + 6, y + 3, TEXT, false);
                            int top = Math.max(y, listY), bottom = Math.min(y + USE_H - 1, listY + listH);
                            UsageSnapshot.Machine machine = u.machine();
                            clicks.add(new Click(rx, top, rw, Math.max(0, bottom - top), () -> pick(machine)));
                            if (over && tip == null)
                                tip = machineTip(machine);
                        }
                    }
                    y += USE_H;
                }
            }
        }
        g.disableScissor();
        listBar.drawBar(g, listX + listW - 4, listY, 4, listH, listHeight, listH);
        return tip;
    }

    /** A click on a row: it is the picked one; a second click on it at once lights it up in the world. */
    private void pick(UsageSnapshot.Machine m) {
        long now = System.currentTimeMillis();
        String id = m.id();
        selected = id;
        if (id.equals(lastPick) && now - lastPickMs <= 350) {
            lastPick = null;
            light(m);
            return;
        }
        lastPick = id;
        lastPickMs = now;
    }

    private void say(String key) {
        notice = Component.translatable(key);
        noticeUntilMs = System.currentTimeMillis() + 4000;
    }

    /** Lights the machine up in the world for a few seconds, with a line to its interface; says why when it cannot. */
    private void light(UsageSnapshot.Machine m) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !MachineHighlight.available())
            return;
        if (!m.dim().equals(mc.level.dimension().location().toString())) {
            say("gui.twinstar.usage.light.other_dimension");
            return;
        }
        if (!m.loaded()) {
            say("gui.twinstar.usage.light.unloaded");
            return;
        }
        net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.of(m.pos());
        // the side that faces the player, so the marked face is the one that can be seen
        net.minecraft.world.phys.Vec3 d = mc.gameRenderer.getMainCamera().getPosition().subtract(net.minecraft.world.phys.Vec3.atCenterOf(at));
        net.minecraft.core.Direction face = net.minecraft.core.Direction.getNearest(d.x, d.y, d.z);
        net.minecraft.core.BlockPos host = null;
        net.minecraft.core.Direction hostSide = null;
        if (m.side() != UsageStore.TRANSFER_SIDE && m.ifaceDim().equals(m.dim())) {
            host = net.minecraft.core.BlockPos.of(m.ifacePos());
            hostSide = m.side() >= 0 && m.side() < net.minecraft.core.Direction.values().length ? net.minecraft.core.Direction.values()[m.side()] : null;
        }
        MachineHighlight.light(at, face, host, hostSide);
        say("gui.twinstar.usage.light.done");
    }

    /** The picked machine on the right. */
    private @Nullable List<Component> detail(GuiGraphics g, int mx, int my) {
        var m = model;
        UsageSnapshot s = snapshot;
        if (m == null || s == null)
            return null;
        var e = selected == null ? null : m.find(selected);
        if (e == null || detailW <= 0)
            return null;
        UsageSnapshot.Machine mc = e.machine();
        List<Component> tip = null;
        scissor(g, detailX, detailY, detailX + detailW, detailY + detailH);
        int x = detailX + 6, y = detailY + 6 - detailBar.offset, w = detailW - 12;
        int y0 = y;
        g.drawString(font, font.plainSubstrByWidth(mc.name().getString(), w - 12), x, y, TEXT, false);
        y += 11;
        g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui.twinstar.usage.at", pos(mc.pos()), shortDim(mc.dim())).getString(), w),
                x, y, DIM, false);
        y += 10;
        if (mc.side() != UsageStore.TRANSFER_SIDE) {
            Component iface = mc.ifaceName() != null ? mc.ifaceName() : Component.translatable("gui.twinstar.usage.interface_default");
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui.twinstar.usage.via", iface,
                    pos(mc.ifacePos())).getString(), w), x, y, DIM, false);
            y += 10;
        }
        if ((mc.kinds() & UsageStore.HUB) != 0) {
            g.fill(x, y + 1, x + 6, y + 7, HUB);
            g.drawString(font, Component.translatable("gui.twinstar.usage.kind.hub"), x + 10, y, DIM, false);
            y += 10;
        }
        if ((mc.kinds() & UsageStore.STOCK) != 0) {
            g.fill(x, y + 1, x + 6, y + 7, STOCK);
            g.drawString(font, Component.translatable("gui.twinstar.usage.kind.stock"), x + 10, y, DIM, false);
            y += 10;
        }
        int[] sentKinds = {com.lumina.twinstar.monitor.Transfers.PROVIDER, com.lumina.twinstar.monitor.Transfers.EXPORT_BUS,
                com.lumina.twinstar.monitor.Transfers.INTERFACE, com.lumina.twinstar.monitor.Transfers.OTHER, com.lumina.twinstar.monitor.Transfers.IMPORT_BUS};
        int[] sentColors = {PROVIDER, EXPORT, INTERFACE, SENDER, 0xFF6EA8FF};
        String[] sentKeys = {"provider", "export", "interface", "other", "import"};
        for (int i = 0; i < sentKinds.length; i++)
            if ((mc.kinds() & sentKinds[i]) != 0) {
                g.fill(x, y + 1, x + 6, y + 7, sentColors[i]);
                g.drawString(font, Component.translatable("gui.twinstar.usage.kind." + sentKeys[i]), x + 10, y, DIM, false);
                y += 10;
            }
        if (!mc.loaded()) {
            g.drawString(font, Component.translatable("gui.twinstar.usage.unloaded").withStyle(st -> st.withColor(STOCK)), x, y, STOCK, false);
            y += 10;
        }
        y += 4;
        // table head: the three windows and the rate of the chosen one
        int colW = Math.max(30, (w - 90) / 3);
        int nameW = w - colW * 3 - 2;
        int cx = x + nameW;
        for (int k = 0; k < UsageSnapshot.WINDOWS; k++) {
            Component label = Component.translatable("gui.twinstar.usage.window." + k);
            g.drawString(font, label, cx + colW * k + colW - font.width(label), y, k == window ? TEXT : DIM, false);
        }
        y += 11;
        g.fill(x, y - 1, x + w, y, PANEL_LINE);
        y += 2;
        boolean anyRow = false;
        for (UsageSnapshot.Row r : e.allRows()) {
            anyRow = true;
            boolean over = mx >= x && mx < x + w && my >= y && my < y + 18 && my >= detailY && my < detailY + detailH;
            if (over)
                g.fill(x - 2, y, x + w + 2, y + 18, ROW_HOT);
            AEKeyRendering.drawInGui(Minecraft.getInstance(), g, x, y + 1, r.key());
            hits.add(r.key(), x - 2, y, w + 4, 18);
            g.drawString(font, font.plainSubstrByWidth(AEKeyRendering.getDisplayName(r.key()).getString(), nameW - 22), x + 19, y + 5, TEXT, false);
            for (int k = 0; k < UsageSnapshot.WINDOWS; k++) {
                String t = r.totals()[k] <= 0 ? "-" : r.key().formatAmount(r.totals()[k], AmountFormat.SLOT);
                g.drawString(font, t, cx + colW * k + colW - font.width(t), y + 5, k == window ? TEXT : DIM, false);
            }
            if (over)
                tip = itemTip(r, s);
            y += 18;
        }
        long[] other = mc.other();
        if (other[UsageSnapshot.WINDOWS - 1] > 0) {
            g.drawString(font, Component.translatable("gui.twinstar.usage.other"), x + 2, y + 5, DIM, false);
            for (int k = 0; k < UsageSnapshot.WINDOWS; k++) {
                String t = other[k] <= 0 ? "-" : BigAmountFormat.unitForm(BigInteger.valueOf(other[k]));
                g.drawString(font, t, cx + colW * k + colW - font.width(t), y + 5, DIM, false);
            }
            if (mx >= x && mx < x + w && my >= y && my < y + 18 && my >= detailY && my < detailY + detailH)
                tip = List.of(Component.translatable("gui.twinstar.usage.other.tooltip"));
            y += 18;
            anyRow = true;
        }
        if (!anyRow) {
            g.drawString(font, Component.translatable("gui.twinstar.usage.none_used"), x, y + 2, DIM, false);
            y += 12;
        }
        detailHeight = y - y0 + 12;
        g.disableScissor();
        detailBar.offset = Math.max(0, Math.min(detailBar.offset, detailHeight - detailH));
        // the cross that closes the panel (outside the scrolling part)
        int crossX = detailX + detailW - 16, cy = detailY + 3;
        boolean crossOver = mx >= crossX && mx < crossX + 11 && my >= cy && my < cy + 11;
        g.fill(crossX, cy, crossX + 11, cy + 11, crossOver ? BUTTON_HOT : BUTTON_LINE);
        g.fill(crossX + 1, cy + 1, crossX + 10, cy + 10, BUTTON);
        PixelIcon.draw(g, CROSS, crossX + 3, cy + 3, crossOver ? TEXT : DIM);
        clicks.add(new Click(crossX, cy, 11, 11, () -> selected = null));
        detailBar.drawBar(g, detailX + detailW - 4, detailY, 4, detailH, detailHeight, detailH);
        return tip;
    }


    // ───────────────────────────── tooltips and texts ─────────────────────────────

    private static String pos(long packed) {
        return UsageModel.pos(packed);
    }

    private static String shortDim(String dim) {
        int i = dim.indexOf(':');
        return i >= 0 && dim.startsWith("minecraft:") ? dim.substring(i + 1) : dim;
    }

    private List<Component> itemTip(UsageSnapshot.Row r, UsageSnapshot s) {
        List<Component> lines = new ArrayList<>();
        lines.add(AEKeyRendering.getDisplayName(r.key()));
        for (int k = 0; k < UsageSnapshot.WINDOWS; k++) {
            long t = r.totals()[k];
            int color = k == window ? TEXT : DIM;
            lines.add(Component.translatable("gui.twinstar.usage.tip.line", Component.translatable("gui.twinstar.usage.window." + k),
                    r.key().formatAmount(t, AmountFormat.FULL), UsageModel.rateText(r.key(), t, s.spans()[k])).withStyle(st -> st.withColor(color)));
        }
        return lines;
    }

    private List<Component> machineTip(UsageSnapshot.Machine m) {
        List<Component> lines = new ArrayList<>();
        lines.add(m.name());
        lines.add(Component.translatable("gui.twinstar.usage.at", pos(m.pos()), shortDim(m.dim())).withStyle(st -> st.withColor(DIM)));
        lines.add(Component.translatable("gui.twinstar.usage.via",
                m.ifaceName() != null ? m.ifaceName() : Component.translatable("gui.twinstar.usage.interface_default"), pos(m.ifacePos())).withStyle(st -> st.withColor(DIM)));
        lines.add(Component.translatable("gui.twinstar.usage.click").withStyle(st -> st.withColor(DIM)));
        return lines;
    }

    // ───────────────────────────── window mode ─────────────────────────────

    private static final String[] WINDOW_ICON = {"........", ".######.", ".#....#.", ".#....#.", ".#....#.", ".#....#.", ".######.", "........"};
    private static final String[] FULL_ICON = {"########", "#......#", "#.####.#", "#.#..#.#", "#.#..#.#", "#.####.#", "#......#", "########"};
    private static final int MIN_W = 380, MIN_H = 240, GRIP = 10, HEAD_H = 19;
    private static final String KEY_ON = "usage.window", KEY_POS = "usage.window.pos", KEY_SIZE = "usage.window.size";

    // as a window: where it is and how big (kept in the panels file, like the other small panels)
    private static boolean windowed, windowLoaded;
    private static int winX, winY, winW, winH;
    /** where the panel top left corner is on the real screen: (0, 0) as the whole screen */
    private int ox, oy;

    private enum Drag { NONE, MOVE, SIZE }

    private Drag drag = Drag.NONE;

    private static void loadWindow() {
        if (windowLoaded)
            return;
        windowLoaded = true;
        PanelPlacement p = PanelPlacement.shared();
        windowed = p.get(KEY_ON)[0] == 1;
        int[] pos = p.get(KEY_POS), size = p.get(KEY_SIZE);
        winX = pos[0];
        winY = pos[1];
        winW = size[0];
        winH = size[1];
    }

    private static void saveWindow() {
        PanelPlacement p = PanelPlacement.shared();
        p.set(KEY_ON, windowed ? 1 : 0, windowed ? 1 : 0);
        p.set(KEY_POS, winX, winY);
        p.set(KEY_SIZE, winW, winH);
    }

    /** Keeps the window on the screen (and gives it a first size and place: the middle, three fifths). */
    private static void fitWindow(int realW, int realH) {
        if (winW <= 0 || winH <= 0) {
            winW = realW * 3 / 5;
            winH = realH * 3 / 5;
            winX = (realW - Math.max(MIN_W, winW)) / 2;
            winY = (realH - Math.max(MIN_H, winH)) / 2;
        }
        winW = Math.min(realW, Math.max(MIN_W, winW));
        winH = Math.min(realH, Math.max(MIN_H, winH));
        winX = Math.max(0, Math.min(winX, realW - winW));
        winY = Math.max(0, Math.min(winY, realH - winH));
    }

    private void toggleWindow() {
        windowed = !windowed;
        drag = Drag.NONE;
        saveWindow();
    }

    /** A scissor in the panel own coordinates (the scissor of the screen does not follow the pose). */
    private void scissor(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.enableScissor(x1 + ox, y1 + oy, x2 + ox, y2 + oy);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        loadWindow();
        if (!windowed) {
            ox = 0;
            oy = 0;
            renderPanel(g, mx, my, partialTick);
            return;
        }
        int realW = width, realH = height;
        fitWindow(realW, realH);
        g.fill(0, 0, realW, realH, 0x80000000);       // what is behind stays to be seen, dimmed
        g.fill(winX - 1, winY - 1, winX + winW + 1, winY + winH + 1, PANEL_LINE);
        ox = winX;
        oy = winY;
        g.pose().pushPose();
        g.pose().translate(winX, winY, 0);
        width = winW;
        height = winH;
        try {
            renderPanel(g, mx - winX, my - winY, partialTick);
            // the corner that resizes it
            boolean hot = drag == Drag.SIZE || (mx >= winX + winW - GRIP && mx < winX + winW && my >= winY + winH - GRIP && my < winY + winH);
            for (int i = 0; i < 3; i++)
                g.fill(winW - 3 - i * 3, winH - 2, winW - 2 - i * 3, winH - 1, hot ? TEXT : DIM);
            for (int i = 0; i < 3; i++)
                g.fill(winW - 2, winH - 3 - i * 3, winW - 1, winH - 2 - i * 3, hot ? TEXT : DIM);
        } finally {
            width = realW;
            height = realH;
            g.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (!windowed)
            return clickedInner(mx, my, button);
        double vx = mx - winX, vy = my - winY;
        if (vx < 0 || vy < 0 || vx >= winW || vy >= winH)
            return true;                                // outside the window: nothing (and the world behind is not clicked)
        if (button == 0 && vx >= winW - GRIP && vy >= winH - GRIP) {
            drag = Drag.SIZE;
            return true;
        }
        boolean handled = clickedInner(vx, vy, button);
        if (!handled && button == 0 && vy < HEAD_H)
            drag = Drag.MOVE;
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (!windowed)
            return draggedInner(mx, my, button, dx, dy);
        if (drag == Drag.MOVE) {
            winX += (int) Math.round(dx);
            winY += (int) Math.round(dy);
            return true;
        }
        if (drag == Drag.SIZE) {
            winW += (int) Math.round(dx);
            winH += (int) Math.round(dy);
            return true;
        }
        return draggedInner(mx - winX, my - winY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (!windowed)
            return releasedInner(mx, my, button);
        if (drag != Drag.NONE) {
            drag = Drag.NONE;
            saveWindow();
            return true;
        }
        return releasedInner(mx - winX, my - winY, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        return windowed ? scrolledInner(mx - winX, my - winY, delta) : scrolledInner(mx, my, delta);
    }

    // ───────────────────────────── input ─────────────────────────────

    private boolean clickedInner(double mx, double my, int button) {
        boolean inSearch = search.isMouseOver(mx, my) || (mx >= search.getX() - 4 && mx < search.getX() + search.getWidth() + 4 && my >= 4 && my < 19);
        search.setFocused(inSearch);
        if (inSearch)
            return search.mouseClicked(mx, my, button);
        if (button == 0 && (listBar.press(mx, my) || detailBar.press(mx, my)))
            return true;
        if (button == 0)
            for (int i = clicks.size() - 1; i >= 0; i--)
                if (clicks.get(i).has(mx, my)) {
                    clicks.get(i).action().run();
                    return true;
                }
        return super.mouseClicked(mx, my, button);
    }

    private boolean draggedInner(double mx, double my, int button, double dx, double dy) {
        if (button == 0 && (listBar.drag(my) || detailBar.drag(my)))
            return true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    private boolean releasedInner(double mx, double my, int button) {
        boolean held = listBar.release() | detailBar.release();
        return held || super.mouseReleased(mx, my, button);
    }

    private boolean scrolledInner(double mx, double my, double delta) {
        int step = (int) Math.round(-delta * 16);
        if (mx >= detailX && mx < detailX + detailW && my >= detailY && my < detailY + detailH)
            detailBar.offset = Math.max(0, Math.min(detailBar.offset + step, Math.max(0, detailHeight - detailH)));
        else
            listBar.offset = Math.max(0, Math.min(listBar.offset + step, Math.max(0, listHeight - listH)));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (search.isFocused() && keyCode != 256) {     // Esc still leaves
            search.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (!search.isFocused()) {
            search.setFocused(true);    // typing anywhere searches
            search.setValue("");
        }
        return search.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (minecraft != null)
            minecraft.setScreen(back.get());
    }
}
