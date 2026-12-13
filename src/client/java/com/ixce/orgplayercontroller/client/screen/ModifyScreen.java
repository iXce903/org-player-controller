package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.carpetorgaddition.periodic.fakeplayer.FakePlayerStartupAction;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class ModifyScreen extends ControllerScreen {
    // The frame spans from 17 pixels above the body top to 99 pixels below it.
    private static final int BODY_TOP_TO_CENTER = 41;
    private final Screen previous;
    private final String name;
    private PlayerRow player;
    private final List<ButtonWidget> apply = new ArrayList<>();
    private final List<ButtonWidget> clear = new ArrayList<>();
    private final List<TextFieldWidget> delays = new ArrayList<>();

    ModifyScreen(PlayerListScreen list, Screen previous, PlayerRow player) {
        super(list, Text.translatable("gui.org-player-controller.modify_title", player.name()));
        this.previous = previous;
        this.name = player.name();
        this.player = player;
    }

    @Override
    String targetName() {
        return name;
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 130;
        int top = this.height / 2 - BODY_TOP_TO_CENTER;
        String nameArgument = StringArgumentType.escapeIfRequired(this.name);
        this.apply.clear();
        this.clear.clear();
        var drafts = delays.stream().map(field -> field.getText()).toList();
        this.delays.clear();
        for (FakePlayerStartupAction action : FakePlayerStartupAction.values()) {
            int index = this.delays.size();
            int y = top + PANEL_PADDING + index * BUTTON_ROW_STEP;
            String command = "playerManager modify startup " + nameArgument + " " + action;
            TextFieldWidget delay = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                    left + 92, y, 54, BUTTON_HEIGHT, Text.translatable("gui.org-player-controller.startup_delay")));
            delay.setMaxLength(10);
            delay.setTextPredicate(value -> value.isEmpty()
                    || (value.matches("[0-9]+") && Long.parseLong(value) <= Integer.MAX_VALUE));
            delay.setPlaceholder(Text.literal("ticks"));
            if (index < drafts.size()) delay.setText(drafts.get(index));
            this.delays.add(delay);
            this.apply.add(this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.startup_set"),
                    button -> owner().sendCommand(command
                            + (delay.getText().isEmpty() ? "" : " " + delay.getText() + "t"))
            ).dimensions(left + 154, y, 48, BUTTON_HEIGHT).build()));
            this.clear.add(this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.startup_clear"),
                    button -> owner().sendCommand(command + " clear")
            ).dimensions(left + 210, y, 48, BUTTON_HEIGHT).build()));
            delay.setChangedListener(value -> this.updateButtons());
        }
        this.updateButtons();
        this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                .dimensions(left + 87, top + PANEL_PADDING + 3 * BUTTON_ROW_STEP, 86, BUTTON_HEIGHT).build());
    }

    void updateButtons() {
        boolean saved = this.player != null && this.player.saved() && !player.occupied()
                && owner().canUseCommand("playerManager", "modify", "startup");
        FakePlayerStartupAction[] actions = FakePlayerStartupAction.values();
        for (int index = 0; index < this.apply.size(); index++) {
            String value = this.delays.get(index).getText();
            this.apply.get(index).active = saved && (value.isEmpty() || Integer.parseInt(value) > 0);
            this.clear.get(index).active = saved && this.player.startup().containsKey(actions[index].toString());
        }
    }

    void updatePlayer(List<PlayerRow> snapshot) {
        this.player = snapshot.stream().filter(row -> row.name().equalsIgnoreCase(this.name)).findFirst().orElse(null);
        this.updateButtons();
    }

    @Override
    public void close() {
        owner().returnTo(this.previous);
        owner().refreshPlayers();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 130;
        int top = this.height / 2 - BODY_TOP_TO_CENTER;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.textRenderer, this.title, left - PANEL_PADDING, top, left + 258 + PANEL_PADDING,
                top + 2 * PANEL_PADDING + 3 * BUTTON_ROW_STEP + BUTTON_HEIGHT);
        drawInset(context, left - PANEL_PADDING, top, left + 258 + PANEL_PADDING,
                top + 2 * PANEL_PADDING + 3 * BUTTON_ROW_STEP + BUTTON_HEIGHT);
        FakePlayerStartupAction[] actions = FakePlayerStartupAction.values();
        for (int index = 0; index < actions.length; index++) {
            String action = actions[index].toString();
            Integer delay = this.player == null ? null : this.player.startup().get(action);
            Text label = Text.translatable("gui.org-player-controller.startup." + action)
                    .append(delay == null ? "  -" : "  " + delay + "t");
            context.drawText(this.textRenderer, label, left, top + PANEL_PADDING + 4 + index * BUTTON_ROW_STEP, 0xFFDDDDDD, false);
        }
        super.render(context, mouseX, mouseY, delta);
        owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }
}
