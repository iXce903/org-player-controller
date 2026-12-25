package com.ixce.orgplayercontroller.client.screen;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

final class PanelRenderer {
    private PanelRenderer() {}
    static final int VISIBLE_ROWS = 4;
    static final int FRAME_MARGIN = 3;
    static final int BUTTON_HEIGHT = 16;
    static final int BUTTON_ROW_STEP = BUTTON_HEIGHT + 4;
    static final int PANEL_PADDING = FRAME_MARGIN + 3;
    static final int ONLINE = 0xFF55FF55;
    static final int MUTED = 0xFFAAAAAA;
    static final int ACCENT = 0xFF55FFFF;
    static final int ERROR = 0xFFFF5555;
    static final int WARNING = 0xFFFFAA00;

    static Component ui(String key, Object... args) {
        return Component.translatable("gui.org-player-controller." + key, args);
    }

    static String shorten(Font renderer, String value, int width) {
        if (renderer.width(value) <= width) return value;
        int available = width - renderer.width("…");
        if (available < 0) return "";
        String tail = renderer.plainSubstrByWidth(value, available / 3, true);
        return renderer.plainSubstrByWidth(value, available - renderer.width(tail)) + "…" + tail;
    }

    static void drawFrame(GuiGraphicsExtractor context, int bodyLeft, int top, int bodyRight, int bodyBottom) {
        int left = bodyLeft - FRAME_MARGIN;
        int right = bodyRight + FRAME_MARGIN;
        int bottom = bodyBottom + FRAME_MARGIN;
        context.fill(left - 1, top - 1, right + 1, bottom + 1, 0xFF202024);
        context.fill(left, top, right, bottom, 0xFFC4C4C4);
        context.fill(left, top, right, top + 2, 0xFFE3E3E3);
    }

    static void drawInset(GuiGraphicsExtractor context, int left, int top, int right, int bottom) {
        context.fill(left, top, right, bottom, 0xFF191919);
        context.fill(left + 2, top + 2, right - 2, bottom - 2, 0xFF696969);
        context.fill(left + 3, top + 3, right - 3, bottom - 3, 0xFF333333);
        context.fill(left + 2, top + 2, right - 2, top + 3, 0xFFC9C9C9);
    }

    static void drawWindow(GuiGraphicsExtractor context, Font renderer, Component title,
                                   int left, int bodyTop, int right, int bottom) {
        drawFrame(context, left, bodyTop - 16, right, bottom);
        String caption = renderer.plainSubstrByWidth(title.getString(), right - left + 2 * FRAME_MARGIN - 16);
        context.text(renderer, caption, left - FRAME_MARGIN + 8, bodyTop - 11, 0xFF202020, false);
    }
}
