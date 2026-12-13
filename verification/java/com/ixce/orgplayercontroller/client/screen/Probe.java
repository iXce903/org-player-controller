package com.ixce.orgplayercontroller.client.screen;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.world.*;
import net.minecraft.world.level.LevelInfo;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import java.util.*;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.ui;

public class Probe implements ClientModInitializer {
    private MinecraftClient mc;
    private PlayerListScreen list;
    private int t, wait;
    private volatile boolean rejectedHuman;
    private volatile boolean permissionChecked;
    private float originalYaw;
    private boolean started, done;

    void check(boolean ok,String key) {
        if(!ok) throw new AssertionError(key);
        System.out.println("PROBE PASS "+key);
    }
    ButtonWidget button(String key) {
        var label=ui(key).getString();
        return mc.currentScreen.children().stream().filter(e->e instanceof ButtonWidget b && b.visible && b.getMessage().getString().equals(label))
                .map(e->(ButtonWidget)e).findFirst().orElseThrow(()->new AssertionError(key+" missing: "+mc.currentScreen));
    }
    void press(String key) {
        var b=button(key);
        check(b.active,key);
        b.onPress();
    }
    TextFieldWidget field(int index) {
        return mc.currentScreen.children().stream().filter(e->e instanceof TextFieldWidget).map(e->(TextFieldWidget)e).toList().get(index);
    }
    void command(String value){ mc.getNetworkHandler().sendChatCommand(value); }

    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            if(done)return;
            mc=client;
            try {
                if(++wait>1400) throw new AssertionError("timeout "+mc.currentScreen);
                if(!started && mc.currentScreen instanceof TitleScreen title && mc.getOverlay()==null) {
                    started=true;
                    System.out.println("PROBE creating world");
                    var config = DataConfiguration.SAFE_MODE;
                    var settings = new LevelInfo("ProbeWorld", GameMode.CREATIVE, false, Difficulty.NORMAL,
                            true, new GameRules(config.enabledFeatures()), config);
                    mc.createIntegratedServerLoader().createAndStart("ProbeWorld", settings, new GeneratorOptions(123L,false,false),
                            r -> r.getOrThrow(RegistryKeys.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createDimensionsRegistryHolder(), title);
                    return;
                }
                if(mc.player==null || mc.getServer()==null) {
                    if(wait%100==0)System.out.println("PROBE waiting "+mc.currentScreen);
                    return;
                }
                if(t==80 && wait<980 && mc.getNetworkHandler().getPlayerListEntry("TestBOT")==null)return;
                switch(++t) {
                    case 45 -> {
                        var server=mc.getServer();
                        server.execute(()->server.getCommandManager().executeWithPrefix(server.getCommandSource(),"player TestBOT spawn"));
                    }
                    case 85 -> {
                        System.out.println("PROBE client roots "+mc.getNetworkHandler().getCommandDispatcher().getRoot().getChildren().stream().map(n->n.getName()).filter(x->x.startsWith("player")||x.startsWith("carpet")||x.startsWith("opc")).toList());
                        command("playerManager save TestBOT");
                    }
                    case 90 -> {
                        var server = mc.getServer();
                        server.execute(() -> {
                            var host = server.getPlayerManager().getPlayerList().getFirst();
                            try {
                                int result = server.getCommandManager().getDispatcher().execute(
                                        "opcAction turn_left " + host.getNameForScoreboard(), server.getCommandSource());
                                rejectedHuman = result == 0;
                                var root = server.getCommandManager().getDispatcher().getRoot();
                                var low = host.getCommandSource().withLevel(0);
                                boolean allowed = root.getChild("playerManager").canUse(low)
                                        && root.getChild("playerManager").getChild("list").canUse(low)
                                        && root.getChild("player").canUse(low)
                                        && root.getChild("player").getChild("player").canUse(low)
                                        && root.getChild("player").getChild("player").getChild("turn").canUse(low)
                                        && root.getChild("player").getChild("player").getChild("turn").getChild("left").canUse(low);
                                var action = root.getChild("opcAction");
                                permissionChecked = !allowed && !(action.canUse(low) && action.getChild("turn_left").canUse(low));
                            } catch (Exception ex) { ex.printStackTrace(); }
                        });
                    }
                    case 100 -> command("opcGroup set TestBOT alpha");
                    case 115 -> mc.setScreen(list=new PlayerListScreen("TestBOT"));
                    case 120 -> {
                        check(permissionChecked, "level zero action denied");
                        check(rejectedHuman, "server rejects human");
                        check(list.canUseCommand("opcAction", "turn_left"), "guarded actions advertised");
                        list.refreshPlayers();
                        list.confirmRemove(list.selectedDetails, list.selectedDetails.player);
                    }
                    case 130 -> {
                        var roster = PlayerListScreen.class.getDeclaredField("roster");
                        roster.setAccessible(true);
                        check(!((ClientRequests) roster.get(list)).busy(), "confirmation receives roster");
                        mc.currentScreen.children().stream().filter(ButtonWidget.class::isInstance)
                                .map(ButtonWidget.class::cast).toList().get(1).onPress();
                        check(mc.currentScreen == list, "cancel returns to list");
                    }
                    case 135 -> {field(1).setText("probe note");press("save_comment");}
                    case 145 -> {
                        check(list.selectedDetails.player.comment().equals("probe note"),"comment");
                        System.out.println("PROBE roster "+list.allPlayers);
                        check(list.selectedDetails!=null && list.selectedDetails.player.groups().contains("alpha"),"saved bot group");
                        press("control.open");
                    }
                    case 147 -> {
                        originalYaw = mc.getServer().getPlayerManager().getPlayer("TestBOT").getYaw();
                        press("control.turn_left");
                    }
                    case 152 -> {
                        float yaw = mc.getServer().getPlayerManager().getPlayer("TestBOT").getYaw();
                        check(Math.abs(yaw - originalYaw) > 80, "guarded turn applied");
                    }
                    case 153 -> {press("control.forward");press("control.sneak");}
                    case 170 -> {check(button("control.forward").getMessage().getStyle().getColor()!=null,"forward state");press("control.forward");}
                    case 186 -> {
                        check(button("control.forward").getMessage().getStyle().getColor()==null && button("control.sneak").getMessage().getStyle().getColor()!=null,"independent cancel");
                        press("control.sneak");press("control.jump");press("control.interval");
                    }
                    case 205 -> {
                        check(button("control.interval").getMessage().getStyle().getColor()!=null,"interval state");
                        press("control.interval");mc.currentScreen.close();
                    }
                    case 220 -> press("schedule.open");
                    case 230 -> {field(0).setText("120");press("schedule.logout");}
                    case 265 -> {press("schedule.cancel_selected");mc.setScreen(list);}
                    case 285 -> press("modify");
                    case 290 -> {field(0).setText("3");press("startup_set");}
                    case 325 -> {press("startup_clear");mc.setScreen(list);}
                    case 340 -> press("batch.short");
                    case 345 -> {field(0).setText("a".repeat(41));field(2).setText("1");check(!button("batch.spawn").active,"long name blocked");field(0).setText("probe");check(button("batch.spawn").active,"batch");mc.setScreen(list);}
                    case 350 -> {press("group_browser");list.requestRename("alpha","beta");}
                    case 380 -> {check(list.allPlayers.stream().anyMatch(row->row.groups().contains("beta")),"rename");press("group_disconnect");}
                    case 530 -> {check(list.allPlayers.stream().anyMatch(row->row.groups().contains("beta")&&!row.online()),"disconnect");done=true;System.out.println("PROBE DONE");mc.scheduleStop();}
                }
            }catch(Throwable e){done=true;e.printStackTrace();System.out.println("PROBE FAIL "+e);mc.scheduleStop();}
        });
    }
}
