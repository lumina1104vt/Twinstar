package com.lumina.twinstar.client;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEKey;
import appeng.client.gui.implementations.AESubScreen;
import com.lumina.corelib.util.AmountParser;
import com.lumina.twinstar.Twinstar;
import com.lumina.twinstar.client.hover.KeyHit;
import com.lumina.twinstar.client.hover.KeyHover;
import com.lumina.twinstar.client.ui.BackArrow;
import com.lumina.twinstar.client.ui.MarkIcon;
import com.lumina.twinstar.client.ui.PixelIcon;
import com.lumina.twinstar.client.ui.PlanUI;
import com.lumina.twinstar.client.ui.UiKit;
import com.lumina.twinstar.client.ui.UiKit.PixelButton;
import com.lumina.twinstar.order.ItemMark;
import com.lumina.twinstar.order.PlanClock;
import com.lumina.twinstar.order.PlanDeps;
import com.lumina.twinstar.order.PlanMenu;
import com.lumina.twinstar.order.PlanView;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The twin-star plan screen, top to bottom: the target, what is missing, a filter line, every material of the plan once in a
 * grid that never moves, the dependency trace of the selected one, and the buttons. Only what is visible is drawn; lists and
 * dependency walks are worked out when the plan, the filter or the selection changes.
 */
public class PlanScreen extends AbstractContainerScreen<PlanMenu> implements KeyHover {
    /** MAX_W x MAX_H is the panel art; the screen is as wide as three cards of the grid need */
    private static final int MAX_W = 460, MAX_H = 270, WIDTH = 232;
    private static final int HEAD_H = 30, FOOT_H = 36, TOOL_H = 14;
    private static final int CARD_H = 22, CARD_MIN_W = 68, CHIP_H = 17, LINE_H = 11, TRACE_LINES = 6, MARK_W = 11;
    private static final int OK = 0xFF56B4E9, MISSING = 0xFFFF7474, AFFECTED = 0xFFF0A040, CRAFT = 0xFF96ACFF,
            SHARED = 0xFFC890FF, SELECTED = 0xFFC4A8FF, RELATED = 0xFF7864B4, CARD = 0xFF12101C, CARD_EDGE = 0xFF262238,
            MISSING_BG = 0xFF2A1018, MISSING_EDGE = 0xFF783040;
    private static final String[] FILTERS = {"all", "missing", "related"};

    private final Inventory playerInventory;
    private final UiKit.Scroller gridScroll = new UiKit.Scroller(), missingScroll = new UiKit.Scroller(),
            traceScroll = new UiKit.Scroller();
    private PixelButton replan, start, force, bookmark;
    private EditBox search, keepBox;

    private @Nullable PlanView shownView;
    private boolean shownPlanning;
    private String shownError = "";

    // worked out once per plan
    private final List<Integer> cards = new ArrayList<>();      // first row of each material, in the plan's order
    private final Map<AEKey, PlanView.Row> rows = new HashMap<>();
    private final Map<AEKey, Integer> graphIndex = new HashMap<>();
    private @Nullable PlanDeps deps;
    private BitSet affected = new BitSet();
    // and when the filter or the selection changes
    private final List<Integer> visible = new ArrayList<>();
    private List<PlanDeps.Line> trace = List.of();
    private BitSet related = new BitSet();
    private final Set<Integer> folded = new HashSet<>();
    private @Nullable AEKey selected;
    private int filter;
    private boolean traceOpen;

    public PlanScreen(PlanMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.playerInventory = playerInventory;
    }

    /** The crafting graph; a failure is told in the chat and logged. */
    private void openGraph() {
        if (menu.getView() == null || menu.planning) {
            playerInventory.player.displayClientMessage(Component.translatable("gui.twinstar.graph.no_plan"), false);
            return;
        }
        try {
            minecraft.setScreen(new PlanGraphScreen(menu, playerInventory, title));
        } catch (RuntimeException | StackOverflowError e) {
            Twinstar.LOGGER.error("[雙星] 合成圖打不開", e);
            playerInventory.player.displayClientMessage(Component.translatable("gui.twinstar.graph.failed", e.toString()), false);
        }
    }

    @Override
    protected void init() {
        int buttons = 24;
        for (String key : new String[]{"start", "force", "replan", "back"})
            buttons += font.width(Component.translatable("gui.twinstar.plan." + key)) + 8;
        imageWidth = Math.min(width - 8, Math.max(WIDTH, buttons));
        imageHeight = Math.min(height - 8, MAX_H);
        super.init();
        int right = leftPos + imageWidth - 6;
        PixelButton close = new PixelButton(right - 16, topPos + 8, 16, 16, Component.empty(),
                (g, bx, by, w, h, hot) -> BackArrow.draw(g, bx + 3, by + 4), AESubScreen::goBack);
        close.setTooltip(Tooltip.create(menu.getHost().getMainMenuIcon().getHoverName()));
        addRenderableWidget(close);
        PixelButton graph = new PixelButton(right - 35, topPos + 8, 16, 16, Component.empty(),
                (g, bx, by, w, h, hot) -> PixelIcon.draw(g, PixelIcon.TREE, bx + 3, by + 3, UiKit.TEXT), this::openGraph);
        graph.setTooltip(Tooltip.create(Component.translatable("gui.twinstar.graph.open")));
        addRenderableWidget(graph);

        int footerY = topPos + imageHeight - FOOT_H + 14;
        Component startText = Component.translatable("gui.twinstar.plan.start");
        int startW = font.width(startText) + 8;
        start = new PixelButton(right - startW, footerY, startW, 18, startText, menu::start);
        addRenderableWidget(start);
        Component forceText = Component.translatable("gui.twinstar.plan.force");
        int forceW = font.width(forceText) + 8;
        force = new PixelButton(start.getX() - 3 - forceW, footerY, forceW, 18, forceText, menu::startForced);
        force.setTooltip(Tooltip.create(Component.translatable("gui.twinstar.plan.force.tooltip").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("\n")).append(Component.translatable("gui.twinstar.plan.force.risk").withStyle(ChatFormatting.GOLD))));
        addRenderableWidget(force);
        Component replanText = Component.translatable("gui.twinstar.plan.replan");
        int replanW = font.width(replanText) + 8;
        replan = new PixelButton(force.getX() - 3 - replanW, footerY, replanW, 18, replanText, menu::replan);
        addRenderableWidget(replan);
        Component backText = Component.translatable("gui.twinstar.plan.back");
        int backW = font.width(backText) + 8;
        addRenderableWidget(new PixelButton(replan.getX() - 3 - backW, footerY, backW, 18, backText, menu::back));

        Component bookmarkText = Component.translatable("gui.twinstar.plan.bookmark");
        int bookmarkW = UiKit.smallWidth(bookmarkText) + 8;
        bookmark = new PixelButton(right - bookmarkW, topPos + HEAD_H + 1, bookmarkW, 11, Component.empty(),
                (g, bx, by, w, h, hot) -> UiKit.small(g, bookmarkText, bx + 4, by + 2, UiKit.TEXT, w - 6), this::bookmarkMissing);
        bookmark.setTooltip(Tooltip.create(Component.translatable("gui.twinstar.plan.bookmark.button")));
        addRenderableWidget(bookmark);

        String query = search == null ? "" : search.getValue();
        search = new EditBox(font, 0, 0, 90, 9, Component.translatable("gui.twinstar.plan.search"));
        search.setBordered(false);
        search.setWidth(searchW() - 6);
        search.setValue(query);
        search.setResponder(text -> {
            gridScroll.reset();
            showCards();
        });
        keepBox = new EditBox(font, 0, 0, 58, 9, Component.translatable("gui.twinstar.plan.keep"));
        keepBox.setBordered(false);
        keepBox.setMaxLength(60);
        shownView = null;
        refresh();
    }

    /** Follows the menu: planning, the plan's view, a failed start. */
    private void refresh() {
        PlanView view = menu.planning ? null : menu.getView();
        replan.active = !menu.planning;
        // too big for the black hole: starting would only fail
        start.active = view != null && view.complete() && view.fits();
        force.visible = view != null && !view.complete() && view.fits() && view.patterns() > 0;
        bookmark.visible = view != null && !view.missing().isEmpty();
        shownError = menu.error;
        shownPlanning = menu.planning;
        if (view == shownView)
            return;
        shownView = view;
        cards.clear();
        rows.clear();
        graphIndex.clear();
        deps = null;
        affected = new BitSet();
        folded.clear();
        if (view != null) {
            for (int i = 0; i < view.rows().size(); i++)
                if (rows.putIfAbsent(view.rows().get(i).key(), view.rows().get(i)) == null)
                    cards.add(i);
            deps = PlanDeps.of(view.graph());
            Set<Integer> missing = new HashSet<>();
            for (int i = 0; i < view.graph().items().size(); i++) {
                graphIndex.put(view.graph().items().get(i).key(), i);
                if (!view.graph().items().get(i).missing().isEmpty())
                    missing.add(i);
            }
            affected = deps.affected(missing);
        }
        // the selection survives a plan made again (a mark, a kept amount)
        showSelection();
    }

    private void select(AEKey key) {
        selected = key;
        traceOpen = true;
        folded.clear();
        traceScroll.reset();
        showSelection();
    }

    private void showSelection() {
        Integer item = selected == null ? null : graphIndex.get(selected);
        trace = item == null || deps == null ? List.of() : deps.trace(item, folded);
        related = item == null || deps == null ? new BitSet() : deps.related(item);
        if (selected != null) {
            BigInteger kept = menu.keepOf(selected);
            keepBox.setValue(kept == null ? Component.translatable("gui.twinstar.plan.keep.all").getString()
                    : PlanUI.fieldText(kept.toString(), Math.max(1, selected.getAmountPerUnit())));
        }
        showCards();
    }

    private void showCards() {
        visible.clear();
        PlanView view = shownView;
        if (view == null)
            return;
        String query = search.getValue().trim().toLowerCase(Locale.ROOT);
        for (int index : cards) {
            PlanView.Row row = view.rows().get(index);
            boolean show = switch (filter) {
                case 1 -> lacks(row);
                case 2 -> isRelated(row.key());
                default -> true;
            };
            if (show && !query.isEmpty())
                show = AEKeyRendering.getDisplayName(row.key()).getString().toLowerCase(Locale.ROOT).contains(query);
            // what is selected stays in sight, whatever the filter says
            if (show || row.key().equals(selected))
                visible.add(index);
        }
    }

    private static boolean lacks(PlanView.Row row) {
        return !row.missing().isEmpty() || row.missingMachine() != null;
    }

    private boolean isRelated(AEKey key) {
        Integer item = graphIndex.get(key);
        return item != null && related.get(item);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        search.tick();
        keepBox.tick();
        refresh();
    }

    // ── places ──

    private int missingColumns() {
        return Math.max(1, (imageWidth - 18) / 100);
    }

    private int missingContent() {
        return shownView == null ? 0 : (shownView.missing().size() + missingColumns() - 1) / missingColumns() * CHIP_H;
    }

    /** Height of the missing panel: its title and at most two lines of what is missing; one line when nothing is. */
    private int missingH() {
        return missingContent() == 0 ? 14 : 16 + Math.min(2 * CHIP_H, missingContent());
    }

    private int toolY() {
        return topPos + HEAD_H + missingH() + 1;
    }

    private int gridY() {
        return toolY() + TOOL_H + 1;
    }

    private int traceH() {
        if (!traceOpen || trace.isEmpty())
            return 13;
        // never more than leaves two lines of the grid
        int room = topPos + imageHeight - FOOT_H - gridY() - 2 * CARD_H - 17;
        return 15 + Math.max(LINE_H, Math.min(Math.min(TRACE_LINES, trace.size()) * LINE_H, room));
    }

    private int traceY() {
        return topPos + imageHeight - FOOT_H - traceH() - 1;
    }

    private int gridH() {
        return traceY() - gridY() - 2;
    }

    private int columns() {
        return Math.max(1, (imageWidth - 20) / CARD_MIN_W);
    }

    private int cardW() {
        return (imageWidth - 20) / columns();
    }

    private int gridContent() {
        return (visible.size() + columns() - 1) / columns() * CARD_H;
    }

    private int cardX(int card) {
        return leftPos + 7 + card % columns() * cardW();
    }

    private int cardY(int card) {
        return gridY() + card / columns() * CARD_H - gridScroll.offset;
    }

    private int cardAt(double mx, double my) {
        if (shownView == null || !UiKit.inside(mx, my, leftPos + 7, gridY(), columns() * cardW(), gridH()))
            return -1;
        int i = ((int) my - gridY() + gridScroll.offset) / CARD_H * columns() + ((int) mx - leftPos - 7) / cardW();
        return i < visible.size() ? i : -1;
    }

    private boolean onMark(double mx, double my, int card) {
        return UiKit.inside(mx, my, cardX(card) + cardW() - MARK_W - 4, cardY(card) + 5, MARK_W, 11);
    }

    private int chipW() {
        return (imageWidth - 18) / missingColumns();
    }

    private int chipAt(double mx, double my) {
        int y = topPos + HEAD_H + 14;
        if (missingContent() == 0 || !UiKit.inside(mx, my, leftPos + 8, y, missingColumns() * chipW(), missingH() - 16))
            return -1;
        int i = ((int) my - y + missingScroll.offset) / CHIP_H * missingColumns() + ((int) mx - leftPos - 8) / chipW();
        return i < shownView.missing().size() ? i : -1;
    }

    private int traceAt(double mx, double my) {
        if (!traceOpen || trace.isEmpty() || !UiKit.inside(mx, my, leftPos + 7, traceY() + 13, imageWidth - 20, traceH() - 15))
            return -1;
        int i = ((int) my - traceY() - 13 + traceScroll.offset) / LINE_H;
        return i < trace.size() ? i : -1;
    }

    private int filterX(int i) {
        int x = leftPos + 7;
        for (int f = 0; f < i; f++)
            x += filterW(f) + 3;
        return x;
    }

    private int filterW(int i) {
        return UiKit.smallWidth(Component.translatable("gui.twinstar.plan.filter." + FILTERS[i])) + 12;
    }

    private int searchW() {
        return Math.min(96, leftPos + imageWidth - 9 - filterX(FILTERS.length));
    }

    private Component heading() {
        return Component.translatable("gui.twinstar.plan.title").withStyle(s -> s.withBold(true));
    }

    private int targetX() {
        return leftPos + 38 + font.width(heading()) + 10;
    }

    /** The material under the mouse, for JEI and EMI (their A key bookmarks it). */
    @Override
    public @Nullable KeyHit keyAt(double mx, double my) {
        PlanView view = shownView;
        if (view == null)
            return null;
        if (UiKit.inside(mx, my, targetX(), topPos + 8, 16, 16))
            return new KeyHit(view.target(), targetX(), topPos + 8, 16, 16);
        int i = cardAt(mx, my);
        if (i >= 0)
            return new KeyHit(view.rows().get(visible.get(i)).key(), cardX(i), cardY(i), cardW() - 2, CARD_H - 2);
        i = chipAt(mx, my);
        if (i >= 0)
            return new KeyHit(view.missing().get(i).key(), (int) mx - 8, (int) my - 8, 16, 16);
        i = traceAt(mx, my);
        if (i >= 0)
            return new KeyHit(view.graph().items().get(trace.get(i).item()).key(), leftPos + 7,
                    traceY() + 13 + i * LINE_H - traceScroll.offset, imageWidth - 20, LINE_H);
        return null;
    }

    // ── drawing ──

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos, w = imageWidth, h = imageHeight;
        // four quarters, one from each corner of the art: the edges and brackets stay whole at any size
        int lw = w / 2, th = h / 2;
        g.blit(UiKit.PLAN_PANEL, x, y, 0, 0, lw, th, MAX_W, MAX_H);
        g.blit(UiKit.PLAN_PANEL, x + lw, y, MAX_W - (w - lw), 0, w - lw, th, MAX_W, MAX_H);
        g.blit(UiKit.PLAN_PANEL, x, y + th, 0, MAX_H - (h - th), lw, h - th, MAX_W, MAX_H);
        g.blit(UiKit.PLAN_PANEL, x + lw, y + th, MAX_W - (w - lw), MAX_H - (h - th), w - lw, h - th, MAX_W, MAX_H);
        TwinStarBadge.draw(g, x + 3, y);
        g.drawString(font, heading(), x + 38, y + 12, UiKit.TITLE, false);
        PlanView view = shownView;
        if (view != null) {
            int tx = targetX();
            AEKeyRendering.drawInGui(minecraft, g, tx, y + 8, view.target());
            UiKit.small(g, Component.literal("×" + PlanUI.shortText(view.amount(), view.target())), tx + 18, y + 13, UiKit.TEXT,
                    Math.max(0, x + w - 45 - tx - 18));
        }
        drawMissing(g, view, mouseX, mouseY);
        if (view == null)
            return;
        drawTools(g, mouseX, mouseY);
        drawGrid(g, view, mouseX, mouseY);
        drawTrace(g, view, mouseX, mouseY);
        drawStats(g, view);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // drawn in renderBg
    }

    /** What is missing, above everything and untouched by the filters; or one line saying how the plan stands. */
    private void drawMissing(GuiGraphics g, @Nullable PlanView view, int mouseX, int mouseY) {
        int x = leftPos + 6, y = topPos + HEAD_H, w = imageWidth - 12;
        Component text;
        String shape = "▲";
        int color = MISSING;
        if (!shownError.isEmpty() && !shownPlanning) {
            text = PlanUI.errorText(shownError);
        } else if (view == null) {
            shape = "…";
            color = SHARED;
            text = Component.translatable("gui.twinstar.plan.planning");
        } else if (!view.fits()) {
            text = PlanUI.errorText("cpu_too_small");
        } else if (!view.missing().isEmpty()) {
            long machines = view.missing().stream().filter(PlanView.Missing::machine).count();
            long materials = view.missing().size() - machines;
            text = machines == 0 ? Component.translatable("gui.twinstar.plan.missing_title", materials)
                    : materials == 0 ? Component.translatable("gui.twinstar.plan.missing_machines_title", machines)
                    : Component.translatable("gui.twinstar.plan.missing_both_title", materials, machines);
        } else {
            shape = "✔";
            color = OK;
            text = Component.translatable(view.complete() ? "gui.twinstar.plan.complete" : "gui.twinstar.plan.less");
        }
        boolean list = missingContent() > 0;
        if (list)
            UiKit.nineSlice(g, UiKit.INSET_MISSING, x, y, w, missingH(), 5);
        UiKit.small(g, Component.literal(shape + " ").append(text), x + 5, y + 3, color,
                (list ? bookmark.getX() - 4 : x + w) - x - 8);
        if (!list)
            return;
        int cy = y + 14, viewH = missingH() - 16, content = missingContent();
        missingScroll.clamp(content, viewH);
        g.enableScissor(x, cy, x + w, cy + viewH);
        int hovered = chipAt(mouseX, mouseY);
        for (int i = missingScroll.offset / CHIP_H * missingColumns(); i < view.missing().size(); i++) {
            int px = x + 2 + i % missingColumns() * chipW(), py = cy + i / missingColumns() * CHIP_H - missingScroll.offset;
            if (py > cy + viewH)
                break;
            PlanView.Missing m = view.missing().get(i);
            UiKit.box(g, px + 1, py, chipW() - 3, CHIP_H - 1, MISSING_BG, i == hovered ? SELECTED : MISSING_EDGE);
            AEKeyRendering.drawInGui(minecraft, g, px + 2, py, m.key());
            Component amount = m.machine() ? Component.translatable("gui.twinstar.plan.machine")
                    : Component.translatable("gui.twinstar.plan.missing", PlanUI.shortText(m.amount(), m.key()));
            int ax = px + chipW() - 5 - UiKit.smallWidth(amount);
            UiKit.small(g, AEKeyRendering.getDisplayName(m.key()), px + 20, py + 5, UiKit.TEXT, Math.max(0, ax - px - 23));
            UiKit.small(g, amount, ax, py + 5, MISSING, UiKit.smallWidth(amount) + 1);
        }
        g.disableScissor();
        if (content > viewH)
            missingScroll.drawBar(g, x + w - 4, cy, 3, viewH, content, viewH);
    }

    private void drawTools(GuiGraphics g, int mouseX, int mouseY) {
        int y = toolY();
        for (int i = 0; i < FILTERS.length; i++) {
            boolean hot = UiKit.inside(mouseX, mouseY, filterX(i), y, filterW(i), TOOL_H - 2);
            UiKit.box(g, filterX(i), y, filterW(i), TOOL_H - 2, i == filter ? 0xFF2C2642 : CARD,
                    i == filter ? SELECTED : hot ? UiKit.HOVER_EDGE : CARD_EDGE);
            UiKit.small(g, Component.translatable("gui.twinstar.plan.filter." + FILTERS[i]), filterX(i) + 6, y + 3,
                    i == filter ? UiKit.TEXT : UiKit.DIM, filterW(i) - 8);
        }
        int sx = leftPos + imageWidth - 6 - searchW();
        UiKit.box(g, sx, y, searchW(), TOOL_H - 2, 0xFF040408, search.isFocused() ? UiKit.HOVER_EDGE : UiKit.EDGE);
        search.setX(sx + 3);
        search.setY(y + 2);
        search.render(g, mouseX, mouseY, 0);
        if (search.getValue().isEmpty() && !search.isFocused())
            UiKit.small(g, Component.translatable("gui.twinstar.plan.search"), sx + 4, y + 3, UiKit.DIM, searchW() - 8);
    }

    private void drawGrid(GuiGraphics g, PlanView view, int mouseX, int mouseY) {
        int top = gridY(), h = gridH(), content = gridContent();
        gridScroll.clamp(content, h);
        g.enableScissor(leftPos + 6, top, leftPos + imageWidth - 6, top + h);
        int hovered = cardAt(mouseX, mouseY);
        // only the lines in sight
        for (int i = gridScroll.offset / CARD_H * columns(); i < visible.size() && cardY(i) < top + h; i++)
            drawCard(g, view, i, i == hovered, mouseX, mouseY);
        g.disableScissor();
        gridScroll.drawBar(g, leftPos + imageWidth - 10, top, 4, h, content, h);
    }

    private void drawCard(GuiGraphics g, PlanView view, int card, boolean hot, int mouseX, int mouseY) {
        PlanView.Row row = view.rows().get(visible.get(card));
        int x = cardX(card), y = cardY(card), w = cardW() - 2;
        boolean isSelected = row.key().equals(selected);
        boolean isRelated = isRelated(row.key());
        int edge = isSelected ? SELECTED : hot ? UiKit.HOVER_EDGE : isRelated ? RELATED : lacks(row) ? MISSING_EDGE : CARD_EDGE;
        UiKit.box(g, x, y, w, CARD_H - 2, lacks(row) ? MISSING_BG : CARD, edge);
        if (isSelected) {
            // bright corners, so the selection is told by shape too
            for (int cx : new int[]{x, x + w - 4}) {
                g.fill(cx, y, cx + 4, y + 2, SELECTED);
                g.fill(cx, y + CARD_H - 4, cx + 4, y + CARD_H - 2, SELECTED);
            }
        }
        AEKeyRendering.drawInGui(minecraft, g, x + 2, y + 2, row.key());
        boolean markable = row.depth() > 0;
        int room = w - 22 - (markable ? MARK_W + 4 : 2);
        // numbers and signs only: the name and the words are in the tooltip
        UiKit.small(g, Component.literal(PlanUI.shortText(row.amount(), row.key())), x + 21, y + 3, UiKit.TEXT, room);
        UiKit.small(g, sign(row), x + 21, y + 11, UiKit.TEXT, room);
        if (markable)
            drawMarkTag(g, row.key(), x + w - MARK_W - 2, y + 5, mouseX, mouseY);
        // the rest steps back while something is selected
        if (selected != null && !isRelated && !isSelected && !lacks(row))
            g.fill(x + 1, y + 1, x + w - 1, y + CARD_H - 3, 0x60060509);
    }

    /** {@link #state} without its words: a sign and a number. */
    private Component sign(PlanView.Row row) {
        if (!row.missing().isEmpty())
            return PlanUI.coloured(Component.literal("▲ " + PlanUI.shortText(row.missing(), row.key())), MISSING);
        if (row.missingMachine() != null)
            return PlanUI.coloured(Component.literal("▲ ?"), MISSING);
        Component sign = !row.runs().isEmpty()
                ? PlanUI.coloured(Component.literal("↻ " + PlanUI.shortText(row.runs(), null)), CRAFT)
                : row.infinite() ? PlanUI.coloured(Component.literal("∞"), UiKit.GOOD)
                : PlanUI.coloured(Component.literal("■ " + PlanUI.shortText(row.stock(), row.key())), UiKit.DIM);
        Integer item = graphIndex.get(row.key());
        return item != null && affected.get(item)
                ? Component.empty().append(PlanUI.coloured(Component.literal("◇ "), AFFECTED)).append(sign) : sign;
    }

    /** The one thing to know about a material, with a sign of its own so colour is never the only one. */
    private Component state(PlanView.Row row) {
        if (!row.missing().isEmpty())
            return PlanUI.coloured(Component.literal("▲").append(Component.translatable("gui.twinstar.plan.missing",
                    PlanUI.shortText(row.missing(), row.key()))), MISSING);
        if (row.missingMachine() != null)
            return PlanUI.coloured(Component.literal("▲").append(Component.translatable("gui.twinstar.plan.machine")), MISSING);
        Component state = !row.runs().isEmpty()
                ? PlanUI.coloured(Component.translatable("gui.twinstar.plan.runs", PlanUI.shortText(row.runs(), null)), CRAFT)
                : row.infinite() ? PlanUI.coloured(Component.literal("∞ ")
                .append(Component.translatable("gui.twinstar.plan.infinite")), UiKit.GOOD)
                : PlanUI.coloured(Component.translatable("gui.twinstar.plan.stock", PlanUI.shortText(row.stock(), row.key())), UiKit.DIM);
        Integer item = graphIndex.get(row.key());
        return item != null && affected.get(item)
                ? Component.empty().append(PlanUI.coloured(Component.literal("◇"), AFFECTED)).append(state) : state;
    }

    private void drawMarkTag(GuiGraphics g, AEKey key, int x, int y, int mouseX, int mouseY) {
        ItemMark mark = menu.markOf(key);
        boolean hot = UiKit.inside(mouseX, mouseY, x, y, MARK_W, 11);
        int color = switch (mark) {
            case AUTO -> UiKit.DIM;
            case AVOID -> PlanUI.AVOID_COLOR;
            case FREE -> UiKit.GOOD;
            case KEEP -> PlanUI.KEEP_COLOR;
        };
        UiKit.box(g, x, y, MARK_W, 11, 0xFF1E1C2C, hot ? UiKit.HOVER_EDGE : UiKit.EDGE);
        MarkIcon.draw(g, mark, x + 2, y + 2, color);
    }

    private boolean keeping() {
        return selected != null && menu.markOf(selected) == ItemMark.KEEP;
    }

    private void drawTrace(GuiGraphics g, PlanView view, int mouseX, int mouseY) {
        int x = leftPos + 6, y = traceY(), w = imageWidth - 12;
        UiKit.nineSlice(g, UiKit.INSET, x, y, w, traceH(), 5);
        boolean open = traceOpen && !trace.isEmpty();
        Component head = Component.literal(open ? "▼ " : "▶ ").append(Component.translatable("gui.twinstar.plan.trace"));
        UiKit.small(g, head, x + 5, y + 3, UiKit.TITLE, 120);
        Component what = selected == null ? Component.translatable("gui.twinstar.plan.trace.hint")
                : Component.translatable("gui.twinstar.plan.trace.selected", AEKeyRendering.getDisplayName(selected));
        int left = x + 12 + UiKit.smallWidth(head);
        UiKit.small(g, what, left, y + 3, UiKit.DIM, x + w - left - (keeping() ? 106 : 6));
        if (keeping()) {
            Component label = Component.translatable("gui.twinstar.plan.keep");
            UiKit.small(g, label, x + w - 68 - UiKit.smallWidth(label), y + 3, PlanUI.KEEP_COLOR, 40);
            UiKit.box(g, x + w - 66, y + 1, 62, 11, 0xFF040408, PlanUI.KEEP_COLOR);
            keepBox.setX(x + w - 64);
            keepBox.setY(y + 3);
            keepBox.render(g, mouseX, mouseY, 0);
        }
        if (!open)
            return;
        int top = y + 13, h = traceH() - 15, content = trace.size() * LINE_H;
        traceScroll.clamp(content, h);
        g.enableScissor(x, top, x + w, top + h);
        int hovered = traceAt(mouseX, mouseY);
        int stateX = x + w - 72, amountX = stateX - 36;
        for (int i = traceScroll.offset / LINE_H; i < trace.size(); i++) {
            int ly = top + i * LINE_H - traceScroll.offset;
            if (ly >= top + h)
                break;
            PlanDeps.Line line = trace.get(i);
            var item = view.graph().items().get(line.item());
            if (i == hovered)
                g.fill(x + 2, ly, x + w - 8, ly + LINE_H, 0xFF1C1830);
            int depth = Math.min(line.depth(), 12);
            int ix = x + 6 + depth * 9;
            if (depth > 0) {
                g.fill(ix - 6, ly, ix - 5, ly + (line.last() ? 6 : LINE_H), RELATED);
                g.fill(ix - 6, ly + 5, ix - 1, ly + 6, RELATED);
            }
            if (line.parent())
                g.drawString(font, folded.contains(line.item()) ? "+" : "-", ix, ly + 2, SELECTED, false);
            g.pose().pushPose();
            g.pose().translate(ix + 7, ly + 1, 0);
            g.pose().scale(0.6f, 0.6f, 0.6f);
            AEKeyRendering.drawInGui(minecraft, g, 0, 0, item.key());
            g.pose().popPose();
            UiKit.small(g, AEKeyRendering.getDisplayName(item.key()), ix + 20, ly + 2, UiKit.TEXT, Math.max(0, amountX - ix - 24));
            UiKit.small(g, Component.literal("×" + PlanUI.shortText(item.used(), item.key())), amountX, ly + 2, UiKit.TEXT, 34);
            PlanView.Row row = rows.get(item.key());
            Component state = line.shared() ? PlanUI.coloured(Component.literal("↑ ")
                    .append(Component.translatable("gui.twinstar.plan.shared")), SHARED)
                    : row == null ? Component.empty() : state(row);
            UiKit.small(g, state, stateX, ly + 2, UiKit.TEXT, 64);
        }
        g.disableScissor();
        traceScroll.drawBar(g, x + w - 6, top, 3, h, content, h);
    }

    private void drawStats(GuiGraphics g, PlanView view) {
        int x = leftPos + 8, y = topPos + imageHeight - FOOT_H + 4;
        Component time = PlanClock.line(view);
        int timeX = leftPos + imageWidth - 8 - UiKit.smallWidth(time);
        UiKit.small(g, Component.translatable("gui.twinstar.plan.capacity", PlanUI.shortText(view.usage(), null),
                PlanUI.limit(view.freeCapacity())), x, y, view.fits() ? UiKit.TEXT : MISSING, timeX - x - 4);
        UiKit.small(g, time, timeX, y, UiKit.DIM, leftPos + imageWidth - 8 - timeX + 1);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partialTick);
        if (shownView != null)
            PlanClock.drawn(shownView);
        tooltips(g, mouseX, mouseY);
    }

    private void tooltips(GuiGraphics g, int mouseX, int mouseY) {
        PlanView view = shownView;
        if (view == null)
            return;
        List<Component> lines = null;
        int i = cardAt(mouseX, mouseY);
        if (i >= 0) {
            PlanView.Row row = view.rows().get(visible.get(i));
            if (row.depth() > 0 && onMark(mouseX, mouseY, i)) {
                String name = menu.markOf(row.key()).name().toLowerCase(Locale.ROOT);
                lines = List.of(Component.translatable("gui.twinstar.plan.mark." + name + ".tooltip"),
                        PlanUI.coloured(Component.translatable("gui.twinstar.plan.mark.click"), UiKit.DIM));
            } else {
                lines = new ArrayList<>(PlanUI.rowTooltip(row));
                Integer item = graphIndex.get(row.key());
                if (item != null && affected.get(item))
                    lines.add(PlanUI.coloured(Component.literal("◇ ")
                            .append(Component.translatable("gui.twinstar.plan.affected")), AFFECTED));
            }
        } else if ((i = chipAt(mouseX, mouseY)) >= 0) {
            PlanView.Missing m = view.missing().get(i);
            lines = List.of(AEKeyRendering.getDisplayName(m.key()), PlanUI.coloured(m.machine()
                    ? Component.translatable("gui.twinstar.plan.machine.tooltip")
                    : Component.translatable("gui.twinstar.plan.missing", PlanUI.fullText(m.amount(), m.key())), MISSING));
        } else if ((i = traceAt(mouseX, mouseY)) >= 0) {
            PlanView.Row row = rows.get(view.graph().items().get(trace.get(i).item()).key());
            lines = row == null ? null : PlanUI.rowTooltip(row);
        } else if (UiKit.inside(mouseX, mouseY, targetX(), topPos + 8, leftPos + imageWidth - 45 - targetX(), 16)
                || UiKit.inside(mouseX, mouseY, leftPos + 8, topPos + imageHeight - FOOT_H, imageWidth - 16, 13)) {
            lines = new ArrayList<>(List.of(AEKeyRendering.getDisplayName(view.target()),
                    Component.literal("×" + PlanUI.fullText(view.amount(), view.target())),
                    Component.translatable("gui.twinstar.plan.capacity.tooltip", PlanUI.fullText(view.usage(), null),
                            view.freeCapacity().isEmpty() ? "∞" : PlanUI.fullText(view.freeCapacity(), null))));
            lines.add(Component.translatable("gui.twinstar.plan.patterns", view.patterns()));
            lines.add(Component.translatable("gui.twinstar.plan.parallel", PlanUI.limit(view.parallel())));
            lines.addAll(PlanClock.steps(view));
        }
        if (lines != null)
            g.renderTooltip(font, lines, Optional.empty(), mouseX, mouseY);
    }

    /**
     * Puts every missing material (and machine) into JEI / EMI in one go. Tells how many were new, or that JEI / EMI cannot
     * take them (not loaded yet).
     */
    private void bookmarkMissing() {
        PlanView view = shownView;
        if (view == null)
            return;
        if (!Bookmarks.available()) {
            playerInventory.player.displayClientMessage(Component.translatable("gui.twinstar.plan.bookmark.unavailable"), true);
            return;
        }
        List<AEKey> keys = view.missing().stream().map(PlanView.Missing::key).distinct().toList();
        int added = Bookmarks.add(keys);
        playerInventory.player.displayClientMessage(Component.translatable(
                added > 0 ? "gui.twinstar.plan.bookmark.done" : "gui.twinstar.plan.bookmark.none", added, keys.size()), true);
    }

    // ── input ──

    /** Scrolls the grid to a material, if the filter shows it. */
    private void reveal(AEKey key) {
        for (int i = 0; i < visible.size(); i++)
            if (shownView.rows().get(visible.get(i)).key().equals(key)) {
                gridScroll.offset = i / columns() * CARD_H;
                gridScroll.clamp(gridContent(), gridH());
                return;
            }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        PlanView view = shownView;
        if (view == null || button != 0)
            return super.mouseClicked(mx, my, button);
        if (gridScroll.press(mx, my) || missingScroll.press(mx, my) || traceScroll.press(mx, my))
            return true;
        search.setFocused(UiKit.inside(mx, my, leftPos + imageWidth - 6 - searchW(), toolY(), searchW(), TOOL_H - 2));
        keepBox.setFocused(keeping() && UiKit.inside(mx, my, leftPos + imageWidth - 72, traceY() + 1, 62, 11));
        if (search.isFocused() || keepBox.isFocused()) {
            (search.isFocused() ? search : keepBox).mouseClicked(mx, my, button);
            return true;
        }
        for (int i = 0; i < FILTERS.length; i++)
            if (UiKit.inside(mx, my, filterX(i), toolY(), filterW(i), TOOL_H - 2)) {
                filter = i;
                gridScroll.reset();
                showCards();
                return true;
            }
        int i = cardAt(mx, my);
        if (i >= 0) {
            int index = visible.get(i);
            PlanView.Row row = view.rows().get(index);
            if (row.depth() > 0 && onMark(mx, my, i))
                menu.mark(new PlanMenu.MarkRequest(index, menu.markOf(row.key()).next().ordinal()));
            else
                select(row.key());
            return true;
        }
        i = chipAt(mx, my);
        if (i >= 0) {
            PlanView.Missing m = view.missing().get(i);
            // a missing machine selects the first material it should have made
            cards.stream().map(view.rows()::get)
                    .filter(r -> m.machine() ? m.key().equals(r.missingMachine()) : m.key().equals(r.key()))
                    .findFirst().ifPresent(r -> {
                        select(r.key());
                        reveal(r.key());
                    });
            return true;
        }
        if (!trace.isEmpty() && UiKit.inside(mx, my, leftPos + 6, traceY(), 80, 13)) {
            traceOpen = !traceOpen;
            return true;
        }
        i = traceAt(mx, my);
        if (i >= 0) {
            PlanDeps.Line line = trace.get(i);
            int ix = leftPos + 12 + Math.min(line.depth(), 12) * 9;
            if (line.parent() && mx >= ix - 2 && mx < ix + 7) {
                if (!folded.remove(line.item()))
                    folded.add(line.item());
                trace = deps.trace(graphIndex.get(selected), folded);
            } else {
                // looked up in the grid; the trace stays as it is
                reveal(view.graph().items().get(line.item()).key());
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button == 0 && (gridScroll.drag(my) || missingScroll.drag(my) || traceScroll.drag(my)))
            return true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        boolean held = gridScroll.release() | missingScroll.release() | traceScroll.release();
        return held || super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (shownView != null) {
            if (UiKit.inside(mx, my, leftPos, gridY(), imageWidth, gridH())
                    && gridScroll.wheel(delta, gridContent(), gridH(), CARD_H))
                return true;
            if (UiKit.inside(mx, my, leftPos, topPos + HEAD_H, imageWidth, missingH())
                    && missingScroll.wheel(delta, missingContent(), missingH() - 16, CHIP_H))
                return true;
            if (UiKit.inside(mx, my, leftPos, traceY(), imageWidth, traceH())
                    && traceScroll.wheel(delta, trace.size() * LINE_H, traceH() - 15, LINE_H))
                return true;
        }
        return super.mouseScrolled(mx, my, delta);
    }

    private void submitKeep() {
        PlanView view = shownView;
        if (view == null || selected == null)
            return;
        int perUnit = Math.max(1, selected.getAmountPerUnit());
        BigDecimal v = AmountParser.parse(keepBox.getValue());
        // anything that is not a number ("all", empty) keeps it whole
        String amount = v == null || v.signum() < 0 ? ""
                : v.multiply(BigDecimal.valueOf(perUnit)).setScale(0, RoundingMode.CEILING).toBigInteger().toString();
        for (int index : cards)
            if (view.rows().get(index).key().equals(selected))
                menu.mark(new PlanMenu.MarkRequest(index, ItemMark.KEEP.ordinal(), amount));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean enter = keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER;
        for (EditBox box : new EditBox[]{search, keepBox}) {
            if (!box.isFocused() || keyCode == GLFW.GLFW_KEY_ESCAPE)
                continue;
            if (enter) {
                if (box == keepBox)
                    submitKeep();
                return true;
            }
            return box.keyPressed(keyCode, scanCode, modifiers) || box.canConsumeInput();    // E must not close it
        }
        if (super.keyPressed(keyCode, scanCode, modifiers))
            return true;
        // Enter anywhere starts the order, as the start button does (nothing while it is not usable)
        if (enter) {
            if (start.active)
                menu.start();
            return true;
        }
        return false;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (search.isFocused())
            return search.charTyped(c, modifiers);
        if (keepBox.isFocused())
            return keepBox.charTyped(c, modifiers);
        return super.charTyped(c, modifiers);
    }
}
