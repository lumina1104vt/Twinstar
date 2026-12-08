package com.lumina.twinstar.client.ui;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import com.lumina.twinstar.order.ItemMark;

/** A plan-tree mark as a 7x7 pixel icon: auto = hollow ring, avoid = arrow down, free = check mark, keep = padlock. */
public class MarkIcon extends UIElement {
    private static final String[] AUTO = {
            "..###..",
            ".#...#.",
            "#.....#",
            "#.....#",
            "#.....#",
            ".#...#.",
            "..###.."};
    private static final String[] AVOID = {
            "...#...",
            "...#...",
            "...#...",
            "#..#..#",
            ".#.#.#.",
            "..###..",
            "...#..."};
    private static final String[] KEEP = {
            "..###..",
            ".#...#.",
            ".#...#.",
            "#######",
            "###.###",
            "###.###",
            "#######"};
    private static final String[] FREE = {
            "......#",
            ".....##",
            "#...##.",
            "##.##..",
            ".###...",
            "..#....",
            "......."};

    private final String[] pixels;
    private final int color;

    public MarkIcon(ItemMark mark, int color) {
        this.pixels = pixelsOf(mark);
        this.color = color;
        layout(layout -> layout.width(7).height(7).flexShrink(0));
    }

    private static String[] pixelsOf(ItemMark mark) {
        return switch (mark) {
            case AUTO -> AUTO;
            case AVOID -> AVOID;
            case FREE -> FREE;
            case KEEP -> KEEP;
        };
    }

    /** The mark at (x, y), outside LDLib2. */
    public static void draw(net.minecraft.client.gui.GuiGraphics g, ItemMark mark, int x, int y, int color) {
        PixelIcon.draw(g, pixelsOf(mark), x, y, color);
    }

    @Override
    public void drawBackgroundAdditional(GUIContext context) {
        PixelIcon.draw(context.graphics, pixels, (int) getPositionX(), (int) getPositionY(), color);
    }
}
