package com.ixce.orgplayercontroller.client.screen;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.core.registries.Registries;
import java.util.*;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.ui;

public class Probe implements ClientModInitializer {
    private Minecraft mc;
    private PlayerListScreen list;
    private int t, wait;
    private volatile boolean rejectedHuman;
    private float originalYaw;
    private boolean started, done;

    private boolean overlayGone() throws ReflectiveOperationException {
        try {
            return mc.gui.getClass().getMethod("overlay").invoke(mc.gui) == null;
        } catch (NoSuchMethodException older) {
            return mc.getClass().getMethod("getOverlay").invoke(mc) == null;
        }
    }

    void check(boolean ok,String key) {
        if(!ok) throw new AssertionError(key);
        System.out.println("PROBE PASS "+key);
    }
    Button button(String key) {
        var label=ui(key).getString();
        return ScreenCompat.current(mc).children().stream().filter(e->e instanceof Button b && ScreenCompat.visible(b) && b.getMessage().getString().equals(label))
                .map(e->(Button)e).findFirst().orElseThrow(()->new AssertionError(key+" missing: "+ScreenCompat.current(mc)));
    }
    private KeyEvent keyEvent() throws ReflectiveOperationException {
        try {
            return KeyEvent.class.getConstructor(int.class,int.class,int.class).newInstance(0,0,0);
        } catch (NoSuchMethodException newer) {
            return KeyEvent.class.getConstructor(int.class,int.class,int.class,boolean.class).newInstance(0,0,0,false);
        }
    }
    void press(String key) throws ReflectiveOperationException {
        var b=button(key);
        check(b.active,key);
        b.onPress(keyEvent());
    }
    EditBox field(int index) {
        return ScreenCompat.current(mc).children().stream().filter(e->e instanceof EditBox).map(e->(EditBox)e).toList().get(index);
    }
    void command(String value){ mc.getConnection().sendCommand(value); }

    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            if(done)return;
            mc=client;
            try {
                if(++wait>1400) throw new AssertionError("timeout "+ScreenCompat.current(mc));
                if(!started && ScreenCompat.current(mc) instanceof TitleScreen title && overlayGone()) {
                    started=true;
                    System.out.println("PROBE creating world");
                    var settings=new LevelSettings("ProbeWorld",GameType.CREATIVE,LevelSettings.DifficultySettings.DEFAULT,true,WorldDataConfiguration.DEFAULT);
                    mc.createWorldOpenFlows().createFreshLevel("ProbeWorld",settings,new WorldOptions(123L,false,false),
                            r->r.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),title);
                    return;
                }
                if(mc.player==null || mc.getSingleplayerServer()==null) {
                    if(wait%100==0)System.out.println("PROBE waiting "+ScreenCompat.current(mc));
                    return;
                }
                if(t==80 && wait<980 && mc.getConnection().getPlayerInfo("TestBOT")==null)return;
                switch(++t) {
                    case 25 -> {
                        var server=mc.getSingleplayerServer();
                        server.execute(()->{
                            var host=server.getPlayerList().getPlayers().getFirst();
                            System.out.println("PROBE host permission "+host.permissions());
                            if(!host.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
                                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"carpet commandPlayerManager true");
                                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"carpet commandPlayer true");
                                server.getCommands().sendCommands(host);
                            }
                        });
                    }
                    case 45 -> {
                        var server=mc.getSingleplayerServer();
                        server.execute(()->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),"player TestBOT spawn"));
                    }
                    case 85 -> {
                        command("playerManager save TestBOT");
                    }
                    case 90 -> {
                        var server = mc.getSingleplayerServer();
                        server.execute(() -> {
                            var host = server.getPlayerList().getPlayers().getFirst();
                            try {
                                int result = com.ixce.orgplayercontroller.PlayerListNetwork.dispatcher(server).execute(
                                        "opcAction turn_left " + host.getScoreboardName(), server.createCommandSourceStack());
                                rejectedHuman = result == 0;
                            } catch (Exception ex) { ex.printStackTrace(); }
                        });
                    }
                    case 100 -> command("opcGroup set TestBOT alpha");
                    case 115 -> ScreenCompat.open(mc, list=new PlayerListScreen("TestBOT"));
                    case 120 -> {
                        check(rejectedHuman, "server rejects human");
                        check(list.canUseCommand("opcAction", "turn_left"), "guarded actions advertised");
                        list.refreshPlayers();
                        list.confirmRemove(list.selectedDetails, list.selectedDetails.player);
                    }
                    case 130 -> {
                        var roster = PlayerListScreen.class.getDeclaredField("roster");
                        roster.setAccessible(true);
                        check(!((ClientRequests) roster.get(list)).busy(), "confirmation receives roster");
                        ScreenCompat.current(mc).children().stream().filter(Button.class::isInstance)
                                .map(Button.class::cast).toList().get(1).onPress(keyEvent());
                        check(ScreenCompat.current(mc) == list, "cancel returns to list");
                    }
                    case 135 -> {field(1).setValue("probe note");press("save_comment");}
                    case 145 -> {
                        check(list.selectedDetails.player.comment().equals("probe note"),"comment");
                        System.out.println("PROBE roster "+list.allPlayers);
                        check(list.selectedDetails!=null && list.selectedDetails.player.groups().contains("alpha"),"saved bot group");
                        press("control.open");
                    }
                    case 147 -> {
                        originalYaw = mc.getSingleplayerServer().getPlayerList().getPlayerByName("TestBOT").getYRot();
                        press("control.turn_left");
                    }
                    case 152 -> {
                        float yaw = mc.getSingleplayerServer().getPlayerList().getPlayerByName("TestBOT").getYRot();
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
                        press("control.interval");ScreenCompat.current(mc).onClose();
                    }
                    case 220 -> press("schedule.open");
                    case 230 -> {field(0).setValue("120");press("schedule.logout");}
                    case 265 -> {press("schedule.cancel_selected");ScreenCompat.open(mc, list);}
                    case 285 -> press("modify");
                    case 290 -> {field(0).setValue("3");press("startup_set");}
                    case 325 -> {press("startup_clear");ScreenCompat.open(mc, list);}
                    case 340 -> press("batch.short");
                    case 345 -> {field(0).setValue("a".repeat(41));field(2).setValue("1");check(!button("batch.spawn").active,"long name blocked");field(0).setValue("probe");check(button("batch.spawn").active,"batch");ScreenCompat.open(mc, list);}
                    case 350 -> {press("group_browser");list.requestRename("alpha","beta");}
                    case 380 -> {check(list.allPlayers.stream().anyMatch(row->row.groups().contains("beta")),"rename");press("group_disconnect");}
                    case 530 -> {check(list.allPlayers.stream().anyMatch(row->row.groups().contains("beta")&&!row.online()),"disconnect");done=true;System.out.println("PROBE DONE");mc.stop();}
                }
            }catch(Throwable e){done=true;e.printStackTrace();System.out.println("PROBE FAIL "+e);mc.stop();}
        });
    }
}
