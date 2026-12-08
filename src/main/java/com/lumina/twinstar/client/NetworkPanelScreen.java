package com.lumina.twinstar.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import com.lumina.twinstar.client.ui.PanelPlacement;
import com.lumina.twinstar.client.ui.PanelWidgets;
import com.lumina.twinstar.client.ui.PixelIcon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The frame the stock requests and the item locations share: one window (or the whole screen; the choice is kept) with a tab for
 * each. A page draws itself in the panel's own coordinates and registers what can be pressed while it draws.
 */
abstract class NetworkPanelScreen extends Screen {
    static final int WINDOW = 0xFF0E0C18, PANEL = 0xFF151224, INSET = 0xFF100E1C, ROW_HOT = 0xFF1C1730, ROW_SELECTED = 0xFF261F45,
            LINE_OUTER = 0xFF3F3666, LINE = 0xFF2E274A, LINE_SOFT = 0xFF221D38, HOVER = 0xFFA78BFA, TEXT = 0xFFE8E4F7, DIM = 0xFF8E85B0,
            MUTED = 0xFF6A628A, ACCENT = 0xFFB794F4, BLUE = 0xFF56B4E9, BLUE_BG = 0xFF122638, ORANGE = 0xFFF09436,
            ORANGE_BG = 0xFF301F10, LAVENDER = 0xFFC4B5FD, LAVENDER_BG = 0xFF241B40, OFF = 0xFF6F678F, OFF_BG = 0xFF181526;
    /** the header with the tabs, and the bar over a column */
    static final int HEAD = 18, TOOL = 22;
    private static final String KEY_FULL = "network.full";
    private static final String[] WINDOW_ICON = {"........", ".######.", ".#....#.", ".#....#.", ".#....#.", ".#....#.", ".######.", "........"};
    private static final String[] FULL_ICON = {"########", "#......#", "#.####.#", "#.#..#.#", "#.#..#.#", "#.####.#", "#......#", "########"};

    private final Supplier<Screen> back;
    /** what the terminal underneath lists, with how much of each it showed */
    protected final Map<AEKey, Long> stored;
    protected final List<AEKey> all;
    /** the panel's place and size on the real screen */
    protected int ox, oy, pw, ph;
    private boolean full;
    protected @Nullable List<Component> tip;
    /** true while a page shows a window over itself: the widgets then have to lie above it */
    protected boolean modal;
    private final List<Click> clicks = new ArrayList<>();

    private record Click(int x, int y, int w, int h, Runnable action) {
        boolean has(double mx, double my) {
            return inside(mx, my, x, y, w, h);
        }
    }

    NetworkPanelScreen(Component title, Supplier<Screen> back, Map<AEKey, Long> stored) {
        super(title);
        this.back = back;
        this.stored = stored;
        this.all = new ArrayList<>(stored.keySet());
        this.all.sort(Comparator.comparing(NetworkPanelScreen::name));
        this.full = PanelPlacement.shared().get(KEY_FULL)[0] == 1;
    }

    /** The page under the header, in panel coordinates. */
    abstract void drawPage(GuiGraphics g, int mx, int my);

    abstract boolean isStockPage();

    static String name(AEKey key) {
        return AEKeyRendering.getDisplayName(key).getString();
    }

    List<AEKey> matching(String query) {
        String q = query.trim().toLowerCase();
        return q.isEmpty() ? all : all.stream().filter(k -> name(k).toLowerCase().contains(q)).toList();
    }

    @Override
    protected void init() {
        if (full) {
            ox = 0;
            oy = 0;
            pw = width;
            ph = height;
        } else {
            pw = Math.min(width - 12, 460);
            ph = Math.min(height - 12, 290);
            ox = (width - pw) / 2;
            oy = (height - ph) / 2;
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        tip = null;
        clicks.clear();
        g.fill(0, 0, width, height, full ? WINDOW : 0xB0090811);
        if (!full)
            g.fill(ox - 1, oy - 1, ox + pw + 1, oy + ph + 1, LINE_OUTER);
        int mx = mouseX - ox, my = mouseY - oy;
        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.fill(0, 0, pw, ph, WINDOW);
        drawHeader(g, mx, my);
        drawPage(g, mx, my);
        g.pose().popPose();
        g.pose().pushPose();
        g.pose().translate(0, 0, modal ? 400 : 0);
        // not super.render: on newer versions that draws the background again over the panel
        for (var widget : renderables)
            widget.render(g, mouseX, mouseY, partialTick);
        g.pose().popPose();
        if (tip != null)
            g.renderComponentTooltip(font, tip, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphics g, int mx, int my) {
        g.fill(0, 0, pw, HEAD, PANEL);
        g.fill(0, HEAD - 1, pw, HEAD, LINE);
        var current = isStockPage() ? TerminalTabs.Tab.REQUESTS : TerminalTabs.Tab.FINDER;
        TerminalTabs.draw(g, font, mx, my, current, pw - 22);
        var tabs = new TerminalTabs(back, stored);
        var over = TerminalTabs.at(font, mx, my, pw - 22);
        if (over != null && over != current)
            click(mx, my, 1, 1, () -> tabs.open(over));
        boolean hot = inside(mx, my, pw - 18, 2, 14, 14);
        g.fill(pw - 18, 2, pw - 4, 16, hot ? HOVER : LINE);
        g.fill(pw - 17, 3, pw - 5, 15, OFF_BG);
        PixelIcon.draw(g, full ? WINDOW_ICON : FULL_ICON, pw - 15, 5, hot ? TEXT : DIM);
        if (hot)
            tip = List.of(Component.translatable(full ? "gui.twinstar.usage.mode.window" : "gui.twinstar.usage.mode.full"));
        click(pw - 18, 2, 14, 14, () -> {
            full = !full;
            PanelPlacement.shared().set(KEY_FULL, full ? 1 : 0, 0);
            rebuildWidgets();
        });
    }

    static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Something that can be pressed; the one registered last lies on top. */
    void click(int x, int y, int w, int h, Runnable action) {
        if (w > 0 && h > 0)
            clicks.add(new Click(x, y, w, h, action));
    }

    /** Drops everything registered so far (a window opens over it). */
    void blockClicks() {
        clicks.clear();
        tip = null;
    }

    void button(GuiGraphics g, int mx, int my, int x, int y, int w, Component text, boolean active, Runnable action) {
        PanelWidgets.button(g, font, x, y, w, 14, text, active, active && inside(mx, my, x, y, w, 14));
        if (active)
            click(x, y, w, 14, action);
    }

    void text(GuiGraphics g, String text, int x, int y, int color, int maxWidth) {
        if (maxWidth <= 0)
            return;
        if (font.width(text) > maxWidth)
            text = font.plainSubstrByWidth(text, Math.max(0, maxWidth - font.width("…"))) + "…";
        g.drawString(font, text, x, y, color, false);
    }

    /** A framed word; returns its width. */
    int tag(GuiGraphics g, Component label, int x, int y, int color, int fill) {
        int w = font.width(label) + 6;
        g.fill(x, y, x + w, y + 11, color);
        g.fill(x + 1, y + 1, x + w - 1, y + 10, fill);
        g.drawString(font, label, x + 3, y + 2, color, false);
        return w;
    }

    /** Centred lines from {@code y} on; returns the y under them. */
    int centred(GuiGraphics g, Component text, int x, int y, int w, int color) {
        for (FormattedCharSequence line : font.split(text, Math.max(20, w - 16))) {
            g.drawString(font, line, x + (w - font.width(line)) / 2, y, color, false);
            y += 10;
        }
        return y;
    }

    /** Four blocks lighting up in turn. */
    void loader(GuiGraphics g, int cx, int y) {
        int lit = (int) (System.currentTimeMillis() / 200 % 4);
        for (int i = 0; i < 4; i++)
            g.fill(cx - 14 + i * 8, y, cx - 9 + i * 8, y + 5, i == lit ? ACCENT : LINE);
    }

    /** A scissor in the panel's own coordinates (the scissor does not follow the pose). */
    void scissor(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.enableScissor(x1 + ox, y1 + oy, x2 + ox, y2 + oy);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0)
            for (int i = clicks.size() - 1; i >= 0; i--)
                if (clicks.get(i).has(mouseX - ox, mouseY - oy)) {
                    clicks.get(i).action().run();
                    return true;
                }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(back.get());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
