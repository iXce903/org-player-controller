package com.ixce.orgplayercontroller.client.screen;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

final class PanelRenderer {
    private PanelRenderer() {}
    static final int VISIBLE_ROWS = 4;
    static final int FRAME_MARGIN = 3;
    static final int BUTTON_HEIGHT = 16;
    static final int BUTTON_ROW_STEP = BUTTON_HEIGHT + 4;
    static final int PANEL_PADDING = FRAME_MARGIN + 3;
    static void drawFrame(DrawContext context, int bodyLeft, int top, int bodyRight, int bodyBottom) {
        int left = bodyLeft - FRAME_MARGIN;
        int right = bodyRight + FRAME_MARGIN;
        int bottom = bodyBottom + FRAME_MARGIN;
        context.fill(left - 1, top - 1, right + 1, bottom + 1, 0xFF202024);
        context.fill(left, top, right, bottom, 0xFFC4C4C4);
        context.fill(left, top, right, top + 2, 0xFFE3E3E3);
    }

    static void drawInset(DrawContext context, int left, int top, int right, int bottom) {
        context.fill(left, top, right, bottom, 0xFF191919);
        context.fill(left + 2, top + 2, right - 2, bottom - 2, 0xFF696969);
        context.fill(left + 3, top + 3, right - 3, bottom - 3, 0xFF333333);
        context.fill(left + 2, top + 2, right - 2, top + 3, 0xFFC9C9C9);
    }

    static void drawWindow(DrawContext context, TextRenderer renderer, Text title,
                                   int left, int bodyTop, int right, int bottom) {
        drawFrame(context, left, bodyTop - 16, right, bottom);
        String caption = renderer.trimToWidth(title.getString(), right - left + 2 * FRAME_MARGIN - 16);
        context.drawText(renderer, caption, left - FRAME_MARGIN + 8, bodyTop - 11, 0xFF202020, false);
    }
}
