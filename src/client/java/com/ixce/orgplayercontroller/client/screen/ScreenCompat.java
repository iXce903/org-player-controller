package com.ixce.orgplayercontroller.client.screen;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;

public final class ScreenCompat {
    private ScreenCompat() {}

    public static Screen current(Minecraft client) {
        //? if >=26.2 {
        return client.gui.screen();
        //?} else {
        /*return client.screen;
        *///?}
    }

    public static void open(Minecraft client, Screen screen) {
        //? if >=26.2 {
        client.gui.setScreen(screen);
        //?} else {
        /*client.setScreen(screen);
        *///?}
    }

    static boolean visible(AbstractWidget widget) {
        //? if <26.4 {
        return widget.visible;
        //?} else {
        /*return widget.isVisible();
        *///?}
    }

    static void setVisible(AbstractWidget widget, boolean visible) {
        //? if <26.4 {
        widget.visible = visible;
        //?} else {
        /*widget.setVisible(visible);
        *///?}
    }
}
