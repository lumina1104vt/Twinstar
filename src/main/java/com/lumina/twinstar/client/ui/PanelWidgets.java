package com.lumina.twinstar.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * The flat dark look of the twin-star screens for the pieces a screen draws itself: a button (dark, with a violet edge that lights
 * up under the mouse) and the frame of a text field whose own box is drawn without its border.
 */
public final class PanelWidgets {
    private static final int BUTTON = 0xFF1E1C2C, BUTTON_LINE = 0xFF4E4474, BUTTON_HOT = 0xFFA082F0, BUTTON_HOT_FILL = 0xFF2C2642,
            OFF_LINE = 0xFF282634, OFF_FILL = 0xFF101016, OFF_TEXT = 0xFF64647A, TEXT = 0xFFDEDEEA,
            FIELD_LINE = 0xFF3A3458, FIELD_FOCUS = 0xFFA082F0, FIELD_FILL = 0xFF040408;

    private PanelWidgets() {
    }

    /** A button of {@code w} x {@code h} at (x, y); the caption is centred. */
    public static void button(GuiGraphics g, Font font, int x, int y, int w, int h, Component caption, boolean active, boolean hot) {
        g.fill(x, y, x + w, y + h, !active ? OFF_LINE : hot ? BUTTON_HOT : BUTTON_LINE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, !active ? OFF_FILL : hot ? BUTTON_HOT_FILL : BUTTON);
        g.drawString(font, caption, x + (w - font.width(caption)) / 2, y + (h - 8) / 2, active ? TEXT : OFF_TEXT, false);
    }

    /** The frame behind a text field (the field itself is set without a border and sits inside it). */
    public static void field(GuiGraphics g, int x, int y, int w, int h, boolean focused) {
        g.fill(x, y, x + w, y + h, focused ? FIELD_FOCUS : FIELD_LINE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, FIELD_FILL);
    }
}
