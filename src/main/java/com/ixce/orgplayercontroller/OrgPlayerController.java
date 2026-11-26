package com.ixce.orgplayercontroller;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class OrgPlayerController implements ModInitializer {
    public static final String MOD_ID = "org-player-controller";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        PlayerListNetwork.register();
        LOGGER.info("Org Player Controller initialized.");
    }
}
