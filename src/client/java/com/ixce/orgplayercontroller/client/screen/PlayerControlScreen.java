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
    private final String name;
    private PlayerRow player;
    private TextFieldWidget interval;
    private final List<Action> actions = new ArrayList<>();

    private record Action(String key, String path, ButtonWidget button) {}

    PlayerControlScreen(PlayerListScreen list, Screen previous, PlayerRow player) {
        super(list, ui("control.title", player.name()));
        this.previous = previous;
        this.player = player;
        this.name = player.name();
    }

    @Override
    String targetName() {
        return name;
    }

    private void action(String key, String path, int x, int y, int width) {
        var button = addDrawableChild(ButtonWidget.builder(ui("control." + key), b -> {
            String suffix = path.endsWith(" interval") ? " " + interval.getText() : "";
            String target = StringArgumentType.escapeIfRequired(name);
            if (owner().canUseCommand("opcToggle", key)) {
                if (path.endsWith(" interval") && (interval.getText().isEmpty() || Integer.parseInt(interval.getText()) == 0)) {
                    suffix = "";
                }
                owner().sendCommand("opcToggle " + key + " " + target + suffix);
            } else {
                String command = legacyUnsneak(key) ? "unsneak" : path;
                owner().sendCommand("player " + target + " " + command + suffix);
            }
        }).dimensions(x, y, width, BUTTON_HEIGHT).build());
        actions.add(new Action(key, path, button));
    }

    @Override
    protected void init() {
        int x = width / 2 - 128;
        int y = height / 2 - 84;
        actions.clear();
        action("attack_once", "attack once", x, y + 19, 126);
        action("use_once", "use once", x + 130, y + 19, 126);
        action("attack", "attack continuous", x, y + 39, 126);
        action("use", "use continuous", x + 130, y + 39, 126);
        action("interval", "attack interval", x, y + 59, 96);
        action("use_interval", "use interval", x + 160, y + 59, 96);
        var state = player == null ? null : player.control();
        int current = state == null ? 0 : Math.max(state.attackInterval(), state.useInterval());
        String draft = interval == null ? Integer.toString(current >= 2 ? current : 10) : interval.getText();
        interval = addDrawableChild(new TextFieldWidget(textRenderer, x + 100, y + 59, 56, BUTTON_HEIGHT, ui("control.ticks")));
        interval.setMaxLength(10);
        interval.setTooltip(Tooltip.of(ui("control.ticks")));
        interval.setTextPredicate(v -> v.isEmpty() || v.matches("[0-9]+") && Long.parseLong(v) <= Integer.MAX_VALUE);
        interval.setText(draft);
        interval.setChangedListener(v -> updateButtons());
        String[] directions = {"forward", "backward", "left", "right"};
        for (int i = 0; i < directions.length; i++) {
            action(directions[i], "move " + directions[i], x + i * 43, y + 93, 41);
        }
        action("sneak", "sneak", x + 172, y + 93, 41);
        action("jump", "jump once", x + 215, y + 93, 41);
        action("turn_left", "turn left", x, y + 127, 49);
        action("turn_right", "turn right", x + 52, y + 127, 49);
        action("turn_back", "turn back", x + 104, y + 127, 49);
        action("up", "look up", x + 156, y + 127, 49);
        action("down", "look down", x + 208, y + 127, 48);
        action("stop", "stop", x, y + 155, 126);
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), b -> close())
                .dimensions(x + 130, y + 155, 126, BUTTON_HEIGHT).build());
        updateButtons();
    }

    void updatePlayer(List<PlayerRow> snapshot) {
        player = snapshot.stream().filter(row -> row.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        updateButtons();
    }

    private boolean legacyUnsneak(String key) {
        return key.equals("sneak") && player != null && player.control() != null && player.control().sneaking();
    }

    private void updateButtons() {
        boolean online = player != null && player.online() && player.fake()
                && owner().allPlayers.stream().anyMatch(row -> row.name().equalsIgnoreCase(name) && row.online() && row.fake());
        boolean valid = !interval.getText().isEmpty() && Integer.parseInt(interval.getText()) > 0;
        var state = online ? player.control() : null;
        for (Action action : actions) {
            ButtonWidget button = action.button();
            boolean running = state != null && state.running(action.key());
            boolean toggle = owner().canUseCommand("opcToggle", action.key());
            boolean stand = !toggle && legacyUnsneak(action.key());
            String path = stand ? "unsneak" : action.path();
            button.setTooltip(null);
            button.active = online && owner().permitted(button, ("player player " + path).split(" "))
                    && (valid || !action.path().endsWith(" interval") || running && toggle);
            if (running && button.active) {
                button.setTooltip(Tooltip.of(ui(toggle || stand ? "control.cancel" : "control.legacy")));
            }
            Text label = ui("control." + action.key());
            button.setMessage(running ? label.copy().withColor(0x55FFFF) : label);
        }
    }

    @Override
    public void close() {
        this.client.setScreen(this.previous);
        this.owner().refreshPlayers();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int x = width / 2 - 128;
        int y = height / 2 - 84;
        context.fill(0, 0, width, height, 0x44000000);
        drawWindow(context, textRenderer, title, x - PANEL_PADDING, y, x + 256 + PANEL_PADDING, y + 177);
        drawInset(context, x - PANEL_PADDING, y, x + 256 + PANEL_PADDING, y + 177);
        context.drawText(textRenderer, ui("control.interaction"), x, y + 7, 0xFFDDDDDD, false);
        context.drawText(textRenderer, ui("control.movement"), x, y + 81, 0xFFDDDDDD, false);
        context.drawText(textRenderer, ui("control.view"), x, y + 115, 0xFFDDDDDD, false);
        context.fill(x, y + 149, x + 256, y + 150, 0xFF696969);
        super.render(context, mouseX, mouseY, delta);
        this.owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }
}
