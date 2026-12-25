package com.ixce.orgplayercontroller.client.screen;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

abstract class PanelScreen extends Screen {
    PanelScreen(Component title) {
        super(title);
    }

    @Override
    //? if <26.4 {
    public final void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        drawPanel(context, mouseX, mouseY, delta);
    //?} else {
    /*public final void extractRenderState(GuiGraphicsExtractor context) {
        drawPanel(context, context.mouseX(), context.mouseY(), context.deltaTracker().getGameTimeDeltaPartialTick(false));
    *///?}
    }

    protected void drawPanel(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        //? if <26.4 {
        super.extractRenderState(context, mouseX, mouseY, delta);
        //?} else {
        /*super.extractRenderState(context);
        *///?}
    }
}
