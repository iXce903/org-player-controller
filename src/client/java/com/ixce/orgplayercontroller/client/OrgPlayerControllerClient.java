package com.ixce.orgplayercontroller.client;

import com.ixce.orgplayercontroller.client.screen.ScreenCompat;
import com.ixce.orgplayercontroller.OrgPlayerController;
import com.ixce.orgplayercontroller.PlayerListNetwork;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import com.ixce.orgplayercontroller.client.screen.PlayerListScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;


public final class OrgPlayerControllerClient implements ClientModInitializer {
    private static KeyMapping openControllerKey;

    @Override
    public void onInitializeClient() {
        //? if >=26.3 {
        var keyboard = InputConstants.Type.KEYBOARD;
        //?} else {
        /*var keyboard = InputConstants.Type.KEYSYM;
        *///?}
        var category = KeyMapping.Category.register(net.minecraft.resources.Identifier.fromNamespaceAndPath(OrgPlayerController.MOD_ID, "main"));
        openControllerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.org-player-controller.open",
                keyboard,
                InputConstants.KEY_P,
                category
        ));
        KeyMapping openTargetKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.org-player-controller.open_target",
                keyboard,
                InputConstants.KEY_O,
                category
        ));

        ClientPlayNetworking.registerGlobalReceiver(PlayerListNetwork.Response.ID, (response, context) ->
                PlayerListScreen.receivePlayers(ScreenCompat.current(context.client()), response));
        ClientPlayNetworking.registerGlobalReceiver(PlayerListNetwork.ScheduleResponse.ID, (response, context) ->
                PlayerListScreen.receiveSchedules(ScreenCompat.current(context.client()), response));

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) {
                PlayerListScreen.receiveGameMessage(ScreenCompat.current(Minecraft.getInstance()), message);
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> PlayerListScreen.clearRememberedPlayer());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openTargetKey.consumeClick()) {
                if (ScreenCompat.current(client) == null && client.hitResult instanceof EntityHitResult hit
                        && hit.getEntity() instanceof Player target) {
                    ScreenCompat.open(client, new PlayerListScreen(target.getScoreboardName()));
                }
            }
            while (openControllerKey.consumeClick()) {
                if (ScreenCompat.current(client) == null) {
                    ScreenCompat.open(client, new PlayerListScreen());
                }
            }
        });

        OrgPlayerController.LOGGER.info("Org Player Controller client initialized. Press P to open.");
    }
}
