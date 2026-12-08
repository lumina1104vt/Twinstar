package com.lumina.twinstar.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import com.lumina.twinstar.client.ui.PanelWidgets;
import com.lumina.twinstar.client.ui.PixelIcon;
import com.lumina.twinstar.client.ui.Scroller;
import com.lumina.twinstar.requests.RequestBook;
import com.lumina.twinstar.requests.RequestPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.text.NumberFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What the network is asked to keep in stock. Left: the requests, each with its stock against its target, a bar, what it is doing
 * and a switch. Right: the picked request's state, target and batch size. Adding opens a small window with the items the terminal
 * underneath lists. Amounts are in whole units (items; buckets for fluids). The states differ in mark shape, not only in colour.
 */
public class RequesterScreen extends NetworkPanelScreen {
    private static final int ROW_H = 28, PICK_H = 18, ASK_EVERY_TICKS = 20;

    /** How a request is shown: its key in the language files, its colours and its 7x7 mark. */
    private enum Look {
        SWITCHED_OFF("off", OFF, OFF_BG, ".##.##.", ".##.##.", ".##.##.", ".##.##.", ".##.##.", ".##.##.", ".##.##."),
        MET("idle", BLUE, BLUE_BG, ".......", "......#", ".....#.", "#...#..", "##.#...", ".##....", "..#...."),
        WORKING("working", LAVENDER, LAVENDER_BG, ".......", "#...#..", ".#...#.", "..#...#", ".#...#.", "#...#..", "......."),
        WAITING("waiting", ORANGE, ORANGE_BG, "#######", ".#####.", "..###..", "...#...", "..#.#..", ".#...#.", "#######"),
        /** below the target, not looked at yet */
        PENDING("pending", ORANGE, ORANGE_BG, "#######", ".#...#.", "..#.#..", "...#...", "..#.#..", ".#...#.", "#######");

        final String id;
        final int color, fill;
        final String[] mark;

        Look(String id, int color, int fill, String... mark) {
            this.id = id;
            this.color = color;
            this.fill = fill;
            this.mark = mark;
        }

        static Look of(RequestBook.Info info) {
            return switch (info.state()) {
                case OFF -> SWITCHED_OFF;
                case WORKING -> WORKING;
                case WAITING -> WAITING;
                case IDLE -> info.stock() >= info.target() ? MET : PENDING;
            };
        }

        Component label() {
            return Component.translatable("gui.twinstar.requests.tag." + id);
        }
    }


    private final EditBox search, target, batch;
    private final Scroller listBar = new Scroller(), pickBar = new Scroller();
    private List<AEKey> shown;
    private boolean adding, applyActive;
    private @Nullable AEKey picked, filledFor;
    private int ticks, seenVersion;
    private @Nullable RequestPackets.Reply reply;
    /** an edit was sent: the boxes show the answer once, not each refresh (that would wipe what is being typed) */
    private boolean refillOnReply;

    public RequesterScreen(Supplier<Screen> back, Map<AEKey, Long> stored) {
        super(Component.translatable("gui.twinstar.requests.title"), back, stored);
        RequestPackets.Cache.clear();
        this.seenVersion = RequestPackets.Cache.version();
        var font = Minecraft.getInstance().font;
        this.search = new EditBox(font, 0, 0, 100, 10, Component.translatable("gui.twinstar.requests.search"));
        search.setMaxLength(48);
        search.setBordered(false);
        search.setResponder(t -> refilter());
        this.target = numberBox(font, "gui.twinstar.requests.target");
        this.batch = numberBox(font, "gui.twinstar.requests.batch");
        this.shown = all;
        RequestPackets.Cache.refresh();
    }

    private static EditBox numberBox(net.minecraft.client.gui.Font font, String key) {
        EditBox box = new EditBox(font, 0, 0, 80, 10, Component.translatable(key));
        box.setMaxLength(12);
        box.setBordered(false);
        box.setFilter(t -> t.matches("\\d*"));
        return box;
    }

    public static void open(Supplier<Screen> back, Map<AEKey, Long> stored) {
        Minecraft.getInstance().setScreen(new RequesterScreen(back, stored));
    }

    @Override
    boolean isStockPage() {
        return true;
    }

    private void refilter() {
        shown = matching(search.getValue());
        pickBar.reset();
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(search);
        addRenderableWidget(target);
        addRenderableWidget(batch);
    }

    private int indexOf(@Nullable AEKey key) {
        if (key == null || reply == null)
            return -1;
        for (int i = 0; i < reply.infos().size(); i++)
            if (reply.infos().get(i).key().equals(key))
                return i;
        return -1;
    }

    private static long unit(AEKey key) {
        return Math.max(1, key.getType().getAmountPerUnit());
    }

    private static String unitName(AEKey key) {
        return Component.translatable(key instanceof AEFluidKey ? "gui.twinstar.requests.unit.fluid" : "gui.twinstar.requests.unit.item")
                .getString();
    }

    private static Component kindName(AEKey key) {
        return Component.translatable(key instanceof AEFluidKey ? "gui.twinstar.requests.kind.fluid" : "gui.twinstar.requests.kind.item");
    }

    private static String whole(long amount, AEKey key) {
        return NumberFormat.getIntegerInstance().format(amount / unit(key));
    }

    private static long parse(EditBox box, AEKey key) {
        String v = box.getValue();
        if (v.isEmpty())
            return 0;
        try {
            long n = Long.parseLong(v);
            return n > Long.MAX_VALUE / unit(key) ? Long.MAX_VALUE / unit(key) * unit(key) : n * unit(key);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void applyEdit() {
        int i = indexOf(picked);
        if (i < 0)
            return;
        RequestPackets.Cache.send(new RequestPackets.Edit(RequestPackets.SET, null, i, parse(target, picked), parse(batch, picked),
                reply.infos().get(i).enabled()));
        refillOnReply = true;
    }

    private void toggle(AEKey key) {
        int i = indexOf(key);
        if (i < 0)
            return;
        RequestBook.Info info = reply.infos().get(i);
        RequestPackets.Cache.send(new RequestPackets.Edit(RequestPackets.SET, null, i, info.target(), info.batch(), !info.enabled()));
    }

    @Override
    public void tick() {
        if (ticks++ % ASK_EVERY_TICKS == 0)
            RequestPackets.Cache.refresh();
        int v = RequestPackets.Cache.version();
        if (v != seenVersion) {
            seenVersion = v;
            reply = RequestPackets.Cache.latest();
            if (refillOnReply) {
                refillOnReply = false;
                filledFor = null;
            }
        }
    }

    private int split() {
        return pw - Math.max(150, pw * 2 / 5);
    }

    @Override
    void drawPage(GuiGraphics g, int mx, int my) {
        search.visible = target.visible = batch.visible = false;
        applyActive = false;
        modal = false;
        if (reply == null || !reply.hasHub()) {
            int y = HEAD + (ph - HEAD) / 2 - 20;
            if (reply == null) {
                loader(g, pw / 2, y - 10);
                centred(g, Component.translatable("gui.twinstar.requests.loading"), 0, y, pw, TEXT);
            } else {
                y = centred(g, Component.translatable("gui.twinstar.requests.no_hub.title"), 0, y, pw, TEXT);
                centred(g, Component.translatable("gui.twinstar.requests.no_hub"), pw / 6, y + 4, pw * 2 / 3, DIM);
            }
            return;
        }
        drawList(g, mx, my);
        drawEditor(g, mx, my);
        if (adding)
            drawPicker(g, mx, my);
    }

    private void openPicker() {
        adding = true;
        search.setValue("");
        pickBar.reset();
        setFocused(search);
    }

    private void drawList(GuiGraphics g, int mx, int my) {
        List<RequestBook.Info> infos = reply.infos();
        int sx = split(), top = HEAD + TOOL;
        g.fill(0, HEAD, sx, top, PANEL);
        g.fill(0, top - 1, sx, top, LINE);
        boolean limit = infos.size() >= RequestBook.MAX_REQUESTS;
        Component add = Component.translatable(limit ? "gui.twinstar.requests.limit" : "gui.twinstar.requests.add");
        button(g, mx, my, 5, HEAD + 4, font.width(add) + 14, add, !limit, this::openPicker);
        Component quota = Component.translatable("gui.twinstar.requests.quota", infos.size(), RequestBook.MAX_REQUESTS);
        g.drawString(font, quota, sx - 6 - font.width(quota), HEAD + 7, limit ? ORANGE : DIM, false);
        g.fill(0, top, sx, ph, INSET);
        if (infos.isEmpty()) {
            int y = centred(g, Component.translatable("gui.twinstar.requests.empty.title"), 0, top + 24, sx, TEXT);
            centred(g, Component.translatable("gui.twinstar.requests.empty"), 0, y + 4, sx, DIM);
            return;
        }
        int viewH = ph - top, right = sx - 6;
        listBar.clamp(infos.size() * ROW_H, viewH);
        scissor(g, 0, top, sx, ph);
        for (int i = 0; i < infos.size(); i++) {
            int y = top + i * ROW_H - listBar.offset;
            if (y + ROW_H < top || y > ph)
                continue;
            RequestBook.Info info = infos.get(i);
            AEKey key = info.key();
            Look look = Look.of(info);
            int cy = Math.max(y, top), ch = Math.min(y + ROW_H, ph) - cy;
            boolean hot = !adding && inside(mx, my, 0, cy, right, ch);
            boolean selected = key.equals(picked);
            if (selected || hot)
                g.fill(0, y, right, y + ROW_H - 1, selected ? ROW_SELECTED : ROW_HOT);
            g.fill(0, y + ROW_H - 1, right, y + ROW_H, LINE_SOFT);
            // the picked one has a solid bar on its left, a switched-off one a dashed bar
            if (selected)
                g.fill(0, y, 2, y + ROW_H - 1, ACCENT);
            else if (!info.enabled())
                for (int d = 0; d < ROW_H - 1; d += 5)
                    g.fill(0, y + d, 2, y + Math.min(d + 3, ROW_H - 1), OFF);
            PixelIcon.draw(g, look.mark, 6, y + 10, look.color);
            AEKeyRendering.drawInGui(minecraft, g, 17, y + 5, key);
            Component onOff = Component.translatable(info.enabled() ? "gui.twinstar.requests.on" : "gui.twinstar.requests.off");
            int tw = Math.max(20, font.width(onOff) + 8), tx = right - tw - 4, ty = y + 7;
            String amounts = key.formatAmount(info.stock(), AmountFormat.SLOT) + " / " + key.formatAmount(info.target(), AmountFormat.SLOT);
            int ax = tx - 6 - font.width(amounts);
            text(g, name(key), 37, y + 4, info.enabled() ? TEXT : DIM, ax - 41);
            g.drawString(font, amounts, ax, y + 4, info.enabled() ? TEXT : DIM, false);
            int tagX = tx - 6 - font.width(look.label()) - 6;
            bar(g, 37, y + 18, tagX - 4 - 37, info, look);
            tag(g, look.label(), tagX, y + 15, look.color, look.fill);
            boolean overToggle = !adding && inside(mx, my, tx, ty, tw, 14);
            g.fill(tx, ty, tx + tw, ty + 14, overToggle ? HOVER : info.enabled() ? LAVENDER : LINE);
            g.fill(tx + 1, ty + 1, tx + tw - 1, ty + 13, info.enabled() ? LAVENDER_BG : OFF_BG);
            g.drawString(font, onOff, tx + (tw - font.width(onOff)) / 2, ty + 3, info.enabled() ? TEXT : DIM, false);
            click(0, cy, right, ch, () -> {
                picked = key;
                filledFor = null;
            });
            if (ty >= top && ty + 14 <= ph)
                click(tx, ty, tw, 14, () -> toggle(key));
        }
        g.disableScissor();
        listBar.drawBar(g, sx - 5, top, 4, viewH, infos.size() * ROW_H, viewH);
    }

    /** How full against the target: filled from the left, so it reads without colour. */
    private static void bar(GuiGraphics g, int x, int y, int w, RequestBook.Info info, Look look) {
        if (w < 8)
            return;
        g.fill(x, y, x + w, y + 5, LINE);
        g.fill(x + 1, y + 1, x + w - 1, y + 4, INSET);
        double fraction = info.target() <= 0 ? 1.0 : Math.min(1.0, (double) info.stock() / info.target());
        g.fill(x + 1, y + 1, x + 1 + (int) ((w - 2) * fraction), y + 4, look.color);
    }

    private void drawEditor(GuiGraphics g, int mx, int my) {
        int sx = split(), x = sx + 7, w = pw - sx - 13;
        g.fill(sx, HEAD, pw, ph, PANEL);
        g.fill(sx, HEAD, sx + 1, ph, LINE);
        int i = indexOf(picked);
        if (i < 0) {
            int y = centred(g, Component.translatable("gui.twinstar.requests.none_picked"), sx, HEAD + 14, pw - sx, TEXT);
            y = centred(g, Component.translatable("gui.twinstar.requests.pick"), sx, y + 4, pw - sx, DIM) + 8;
            for (Look look : new Look[]{Look.MET, Look.WORKING, Look.WAITING, Look.SWITCHED_OFF}) {
                if (y + 10 > ph)
                    break;
                PixelIcon.draw(g, look.mark, x + 6, y, look.color);
                g.drawString(font, look.label(), x + 18, y, DIM, false);
                y += 11;
            }
            return;
        }
        RequestBook.Info info = reply.infos().get(i);
        AEKey key = info.key();
        Look look = Look.of(info);
        if (!key.equals(filledFor)) {
            filledFor = key;
            target.setValue(Long.toString(info.target() / unit(key)));
            batch.setValue(Long.toString(info.batch() / unit(key)));
        }
        // a short screen drops the explanation and the two numbers (the list shows them too)
        boolean roomy = ph - HEAD >= 222;
        int y = HEAD + 5;
        g.fill(x, y, x + 20, y + 20, LINE);
        g.fill(x + 1, y + 1, x + 19, y + 19, INSET);
        AEKeyRendering.drawInGui(minecraft, g, x + 2, y + 2, key);
        text(g, name(key), x + 25, y + 2, TEXT, w - 25);
        text(g, kindName(key).getString() + " · " + unitName(key), x + 25, y + 12, DIM, w - 25);
        y += 25;

        List<FormattedCharSequence> desc = roomy
                ? font.split(Component.translatable("gui.twinstar.requests.state." + look.id), w - 10) : List.of();
        if (desc.size() > 3)
            desc = desc.subList(0, 3);
        int boxH = 24 + desc.size() * 10;
        g.fill(x, y, x + w, y + boxH, LINE);
        g.fill(x + 1, y + 1, x + w - 1, y + boxH - 1, INSET);
        PixelIcon.draw(g, look.mark, x + 5, y + 5, look.color);
        tag(g, look.label(), x + 16, y + 3, look.color, look.fill);
        int ly = y + 16;
        for (FormattedCharSequence line : desc) {
            g.drawString(font, line, x + 5, ly, DIM, false);
            ly += 10;
        }
        bar(g, x + 5, ly, w - 10, info, look);
        y += boxH + 4;

        int half = (w - 3) / 2;
        if (roomy) {
            long deficit = Math.max(0, info.target() - info.stock());
            cell(g, x, y, half, "gui.twinstar.requests.stock", whole(info.stock(), key));
            cell(g, x + half + 3, y, w - half - 3, "gui.twinstar.requests.deficit",
                    deficit > 0 ? whole(deficit, key) : Component.translatable("gui.twinstar.requests.tag.idle").getString());
            y += 26;
        }

        y = field(g, target, key, x, y, w, "gui.twinstar.requests.target", "gui.twinstar.requests.apply_hint");
        y = field(g, batch, key, x, y, w, "gui.twinstar.requests.batch", "gui.twinstar.requests.batch.hint");

        applyActive = !adding && (parse(target, key) != info.target() || parse(batch, key) != info.batch());
        button(g, mx, my, x, y, w, Component.translatable("gui.twinstar.requests.apply"), applyActive, this::applyEdit);
        y += 17;
        button(g, mx, my, x, y, half, Component.translatable(info.enabled() ? "gui.twinstar.requests.turn_off" : "gui.twinstar.requests.turn_on"),
                true, () -> toggle(key));
        button(g, mx, my, x + half + 3, y, w - half - 3, Component.translatable("gui.twinstar.requests.remove"), true, () -> {
            int at = indexOf(key);
            if (at >= 0)
                RequestPackets.Cache.send(new RequestPackets.Edit(RequestPackets.REMOVE, null, at, 0, 0, true));
            picked = null;
        });
    }

    private void cell(GuiGraphics g, int x, int y, int w, String label, String value) {
        g.fill(x, y, x + w, y + 23, LINE_SOFT);
        g.fill(x + 1, y + 1, x + w - 1, y + 22, INSET);
        text(g, Component.translatable(label).getString(), x + 4, y + 3, DIM, w - 7);
        text(g, value, x + 4, y + 13, TEXT, w - 7);
    }

    /** A label with its hint, then the box with the unit beside it; returns the y under it. */
    private int field(GuiGraphics g, EditBox box, AEKey key, int x, int y, int w, String label, String hint) {
        Component name = Component.translatable(label), note = Component.translatable(hint);
        g.drawString(font, name, x, y, DIM, false);
        if (font.width(name) + font.width(note) + 6 <= w)
            g.drawString(font, note, x + w - font.width(note), y, MUTED, false);
        String unit = unitName(key);
        int uw = font.width(unit) + 8;
        PanelWidgets.field(g, x, y + 10, w - uw, 14, box.isFocused());
        g.fill(x + w - uw, y + 10, x + w, y + 24, LINE);
        g.drawString(font, unit, x + w - uw + 4, y + 13, DIM, false);
        box.visible = !adding;
        box.setX(ox + x + 4);
        box.setY(oy + y + 13);
        box.setWidth(w - uw - 8);
        return y + 28;
    }

    private int pickerHeight() {
        return Math.min(ph - 16, 220);
    }

    private void drawPicker(GuiGraphics g, int mx, int my) {
        modal = true;
        blockClicks();
        int w = Math.min(pw - 24, 260), h = pickerHeight(), x = (pw - w) / 2, y = (ph - h) / 2;
        // above the item icons of the page underneath
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(0, HEAD, pw, ph, 0xD208060F);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, ACCENT);
        g.fill(x, y, x + w, y + h, PANEL);
        g.drawString(font, Component.translatable("gui.twinstar.requests.picker"), x + 6, y + 6, TEXT, false);
        Component close = Component.translatable("gui.twinstar.requests.close");
        button(g, mx, my, x + w - font.width(close) - 14, y + 3, font.width(close) + 10, close, true, () -> adding = false);
        PanelWidgets.field(g, x + 5, y + 20, w - 10, 14, search.isFocused());
        search.visible = true;
        search.setX(ox + x + 9);
        search.setY(oy + y + 23);
        search.setWidth(w - 18);
        int top = y + 38, viewH = y + h - top, right = x + w - 6;
        g.fill(x, top, x + w, y + h, INSET);
        pickBar.clamp(shown.size() * PICK_H, viewH);
        scissor(g, x, top, right, top + viewH);
        for (int i = 0; i < shown.size(); i++) {
            int ry = top + i * PICK_H - pickBar.offset;
            if (ry + PICK_H < top || ry > top + viewH)
                continue;
            AEKey key = shown.get(i);
            boolean added = indexOf(key) >= 0;
            int cy = Math.max(ry, top), ch = Math.min(ry + PICK_H, top + viewH) - cy;
            if (!added && inside(mx, my, x, cy, right - x, ch))
                g.fill(x, ry, right, ry + PICK_H - 1, ROW_HOT);
            g.fill(x, ry + PICK_H - 1, right, ry + PICK_H, LINE_SOFT);
            AEKeyRendering.drawInGui(minecraft, g, x + 4, ry + 1, key);
            String amount = added ? Component.translatable("gui.twinstar.requests.added").getString()
                    : key.formatAmount(stored.getOrDefault(key, 0L), AmountFormat.SLOT);
            Component kind = kindName(key);
            int ax = right - 4 - font.width(amount), kx = ax - font.width(kind) - 12;
            text(g, name(key), x + 24, ry + 5, added ? MUTED : TEXT, kx - x - 28);
            tag(g, kind, kx, ry + 3, MUTED, WINDOW);
            g.drawString(font, amount, ax, ry + 5, added ? MUTED : DIM, false);
            if (!added)
                click(x, cy, right - x, ch, () -> add(key));
        }
        g.disableScissor();
        pickBar.drawBar(g, x + w - 5, top, 4, viewH, shown.size() * PICK_H, viewH);
        if (shown.isEmpty())
            centred(g, Component.translatable("gui.twinstar.requests.no_items"), x, top + 14, w, DIM);
        g.pose().popPose();
    }

    private void add(AEKey key) {
        RequestPackets.Cache.send(new RequestPackets.Edit(RequestPackets.PUT, key, 0, 64 * unit(key), 0, true));
        picked = key;
        adding = false;
        filledFor = null;
        refillOnReply = true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        double mx = mouseX - ox, my = mouseY - oy;
        if (adding ? pickBar.press(mx, my) : listBar.press(mx, my))
            return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        return listBar.drag(my - oy) || pickBar.drag(my - oy) || super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        boolean held = listBar.release() | pickBar.release();
        return held || super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc closes the small window first
        if (keyCode == 256 && adding) {
            adding = false;
            return true;
        }
        // Enter in a number box sends it
        if ((keyCode == 257 || keyCode == 335) && (target.isFocused() || batch.isFocused()) && applyActive) {
            applyEdit();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double delta) {
        if (reply == null)
            return false;
        if (adding)
            return pickBar.wheel(delta, shown.size() * PICK_H, pickerHeight() - 38, PICK_H * 3);
        return mx - ox < split() && listBar.wheel(delta, reply.infos().size() * ROW_H, ph - HEAD - TOOL, ROW_H);
    }
}
