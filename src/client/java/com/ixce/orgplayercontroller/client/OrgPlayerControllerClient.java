package com.ixce.orgplayercontroller.client;

import com.ixce.orgplayercontroller.OrgPlayerController;
import com.ixce.orgplayercontroller.PlayerListNetwork;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import com.ixce.orgplayercontroller.client.screen.PlayerListScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.EntityHitResult;
import org.lwjgl.glfw.GLFW;

public final class OrgPlayerControllerClient implements ClientModInitializer {
    private static KeyBinding openControllerKey;

    @Override
    public void onInitializeClient() {
        openControllerKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.org-player-controller.open",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_P,
                "category.org-player-controller"
        ));
        KeyBinding openTargetKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.org-player-controller.open_target",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "category.org-player-controller"
        ));

        ClientPlayNetworking.registerGlobalReceiver(PlayerListNetwork.Response.ID, (response, context) ->
                PlayerListScreen.receivePlayers(context.client().currentScreen, response));
        ClientPlayNetworking.registerGlobalReceiver(PlayerListNetwork.ScheduleResponse.ID, (response, context) ->
                PlayerListScreen.receiveSchedules(context.client().currentScreen, response));

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) {
                PlayerListScreen.receiveGameMessage(MinecraftClient.getInstance().currentScreen, message);
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> PlayerListScreen.clearRememberedPlayer());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openTargetKey.wasPressed()) {
                if (client.currentScreen == null && client.crosshairTarget instanceof EntityHitResult hit
                        && hit.getEntity() instanceof PlayerEntity target) {
                    client.setScreen(new PlayerListScreen(target.getNameForScoreboard()));
                }
            }
            while (openControllerKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new PlayerListScreen());
                }
            }
        });

        OrgPlayerController.LOGGER.info("Org Player Controller client initialized. Press P to open.");
    }
}
