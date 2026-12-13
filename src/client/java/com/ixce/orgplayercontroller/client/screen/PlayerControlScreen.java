package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class PlayerControlScreen extends ControllerScreen {
    private final Screen previous;
    private final PlayerRow player;
    private boolean available = true;
    private final List<ButtonWidget> intervalActions = new ArrayList<>();
    private TextFieldWidget interval;
    private final List<ButtonWidget> actions = new ArrayList<>();

    PlayerControlScreen(PlayerListScreen list, Screen previous, PlayerRow player) {
        super(list, Text.translatable("gui.org-player-controller.control.title", player.name()));
        this.previous = previous;
        this.player = player;
    }

    @Override
    String targetName() {
        return player.name();
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 100;
        int top = this.height / 2 - 54;
        String command = "player " + StringArgumentType.escapeIfRequired(this.player.name()) + " ";
        List<String> keys = List.of("attack_once", "use_once", "attack", "use", "sneak", "stop");
        List<String> commands = List.of("attack once", "use once", "attack continuous", "use continuous", "sneak", "stop");
        this.actions.clear();
        for (int index = 0; index < keys.size(); index++) {
            String action = commands.get(index);
            this.actions.add(this.addDrawableChild(ButtonWidget.builder(
                    Text.translatable("gui.org-player-controller.control." + keys.get(index)),
                    button -> this.owner().sendCommand(command + action))
                    .dimensions(left + index % 2 * 102, top + 6 + index / 2 * BUTTON_ROW_STEP, 98, BUTTON_HEIGHT).build()));
        }
        this.interval = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                left, top + 86, 98, BUTTON_HEIGHT, Text.translatable("gui.org-player-controller.control.ticks")));
        this.interval.setMaxLength(10);
        this.interval.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.control.ticks")));
        this.interval.setTextPredicate(value -> value.isEmpty()
                || value.matches("[0-9]+") && Long.parseLong(value) <= Integer.MAX_VALUE);
        int current = this.player.control() == null ? 0 : this.player.control().attackInterval();
        this.interval.setText(Integer.toString(current >= 2 ? current : 10));
        this.intervalActions.clear();
        for (String action : List.of("attack", "use")) {
            String label = action.equals("attack") ? "interval" : "use_interval";
            int x = left + this.intervalActions.size() * 102;
            this.intervalActions.add(this.addDrawableChild(ButtonWidget.builder(
                    Text.translatable("gui.org-player-controller.control." + label),
                    button -> this.owner().sendCommand(command + action + " interval " + this.interval.getText()))
                    .dimensions(x, top + 66, 98, BUTTON_HEIGHT).build()));
        }
        this.interval.setChangedListener(value -> this.updateButtons());
        this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                .dimensions(left + 102, top + 86, 98, BUTTON_HEIGHT).build());
        this.updateButtons();
    }

    void updatePlayer(List<PlayerRow> snapshot) {
        available = snapshot.stream().anyMatch(row -> row.name().equalsIgnoreCase(player.name())
                && row.online() && row.fake());
        updateButtons();
    }

    private void updateButtons() {
        boolean online = available && this.owner().allPlayers.stream().anyMatch(row ->
                row.name().equalsIgnoreCase(this.player.name()) && row.online() && row.fake());
        List<String> paths = List.of("attack once", "use once", "attack continuous", "use continuous", "sneak", "stop");
        for (int i = 0; i < actions.size(); i++) {
            actions.get(i).active = online && owner().canUseCommand(("player player " + paths.get(i)).split(" "));
        }
        String value = this.interval.getText();
        boolean validInterval = !value.isEmpty() && Integer.parseInt(value) >= 1;
        for (int i = 0; i < intervalActions.size(); i++) {
            intervalActions.get(i).active = online && validInterval
                    && owner().canUseCommand("player", "player", i == 0 ? "attack" : "use", "interval");
        }
    }

    @Override
    public void close() {
        this.client.setScreen(this.previous);
        this.owner().refreshPlayers();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 100;
        int top = this.height / 2 - 54;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.textRenderer, this.title, left - PANEL_PADDING, top, left + 200 + PANEL_PADDING, top + 86 + BUTTON_HEIGHT + PANEL_PADDING);
        drawInset(context, left - PANEL_PADDING, top, left + 200 + PANEL_PADDING, top + 86 + BUTTON_HEIGHT + PANEL_PADDING);
        super.render(context, mouseX, mouseY, delta);
        this.owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }
}
