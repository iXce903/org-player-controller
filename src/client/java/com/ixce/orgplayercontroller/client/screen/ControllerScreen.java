package com.ixce.orgplayercontroller.client.screen;

import net.minecraft.network.chat.Component;

abstract class ControllerScreen extends PanelScreen {
    private final PlayerListScreen list;

    ControllerScreen(PlayerListScreen list, Component title) {
        super(title);
        this.list = list;
    }

    final PlayerListScreen owner() {
        return list;
    }

    String targetName() {
        return null;
    }

    @Override
    public void tick() {
        list.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
