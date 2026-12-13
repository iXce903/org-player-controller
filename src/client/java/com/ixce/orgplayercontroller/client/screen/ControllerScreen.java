package com.ixce.orgplayercontroller.client.screen;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

abstract class ControllerScreen extends Screen {
    private final PlayerListScreen list;

    ControllerScreen(PlayerListScreen list, Text title) {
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
    public boolean shouldPause() {
        return false;
    }
}
