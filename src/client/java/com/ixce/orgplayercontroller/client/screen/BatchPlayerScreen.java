package com.ixce.orgplayercontroller.client.screen;

import com.mojang.brigadier.StringReader;
import java.util.Locale;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class BatchPlayerScreen extends ControllerScreen {
    private TextFieldWidget prefix;
    private TextFieldWidget start;
    private TextFieldWidget end;
    private ButtonWidget spawn;
    private ButtonWidget drop;
    private Text preview = Text.empty();
    private Text countLabel = Text.empty();
    private int previewColor;

    BatchPlayerScreen(PlayerListScreen list) {
        super(list, Text.translatable("gui.org-player-controller.batch.open"));
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 126;
        int top = this.height / 2 - 50;
        this.prefix = this.addField(this.prefix, left, top + 19, 252,
                PacketByteBuf.DEFAULT_MAX_STRING_LENGTH - 64, "prefix");
        boolean firstOpen = this.start == null;
        this.start = this.addField(this.start, left, top + 51, 124, 10, "start");
        this.end = this.addField(this.end, left + 128, top + 51, 124, 10, "end");
        if (firstOpen) this.start.setText("1");
        this.start.setTextPredicate(value -> value.matches("[0-9]*"));
        this.end.setTextPredicate(value -> value.matches("[0-9]*"));
        this.spawn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.batch.spawn"),
                button -> this.spawnBatch()).dimensions(left, top + 89, 82, BUTTON_HEIGHT).build());
        this.spawn.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.batch.spawn_location")));
        this.drop = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.batch.drop"),
                button -> this.confirmDrop()).dimensions(left + 85, top + 89, 82, BUTTON_HEIGHT).build());
        this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                .dimensions(left + 170, top + 89, 82, BUTTON_HEIGHT).build());
        this.drop.setTooltip(Tooltip.of(ui("batch.risk")));
        this.setInitialFocus(this.prefix);
        this.prefix.setChangedListener(value -> this.updatePreview());
        this.start.setChangedListener(value -> this.updatePreview());
        this.end.setChangedListener(value -> this.updatePreview());
        this.updatePreview();
    }

    private TextFieldWidget addField(TextFieldWidget previous, int x, int y, int width, int maxLength, String key) {
        Text label = Text.translatable("gui.org-player-controller.batch." + key);
        TextFieldWidget field = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                x, y, width, BUTTON_HEIGHT, label));
        field.setMaxLength(maxLength);
        if (key.equals("prefix")) field.setPlaceholder(ui("batch.example"));
        if (previous != null) {
            field.setText(previous.getText());
        }
        return field;
    }

    private int number(TextFieldWidget field) {
        String value = field.getText();
        long number = value.isEmpty() ? 0 : Long.parseLong(value);
        return number <= MAX_BATCH_NUMBER ? (int) number : 0;
    }

    void updatePreview() {
        int first = this.number(this.start);
        int last = this.number(this.end);
        int count = Math.abs(last - first) + 1;
        boolean numbersEntered = !this.start.getText().isEmpty() && !this.end.getText().isEmpty();
        boolean prefixValid = this.prefix.getText().chars()
                .allMatch(c -> StringReader.isAllowedInUnquotedString((char) c));
        boolean valid = prefixValid && numbersEntered && first > 0 && last > 0 && count <= MAX_BATCH_SIZE
                && !this.prefix.getText().isEmpty();
        boolean canSpawn = this.owner().canUseBatchCommand("spawn");
        boolean canDrop = this.owner().canUseBatchCommand("drop");
        this.spawn.active = valid && canSpawn;
        this.drop.active = valid && canDrop;
        countLabel = Text.empty();
        previewColor = ERROR;
        if (!canSpawn && !canDrop) {
            this.preview = Text.translatable("gui.org-player-controller.batch.unavailable");
        } else if (!prefixValid) {
            preview = ui("batch.invalid_prefix");
        } else if ((!start.getText().isEmpty() && first == 0) || (!end.getText().isEmpty() && last == 0)) {
            this.preview = Text.translatable("gui.org-player-controller.batch.invalid_range", MAX_BATCH_NUMBER);
        } else if (numbersEntered && count > MAX_BATCH_SIZE) {
            this.preview = Text.translatable("gui.org-player-controller.batch.limit", MAX_BATCH_SIZE);
        } else if (valid) {
            String prefix = this.namePrefix();
            this.preview = Text.literal(prefix + Math.min(first, last) + " ~ " + prefix + Math.max(first, last));
            countLabel = ui("batch.count", count);
            previewColor = 0xFFFFFFFF;
        } else if (numbersEntered) {
            preview = ui("batch.missing");
            previewColor = WARNING;
        } else {
            this.preview = Text.empty();
        }
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if ((key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER)
                && getFocused() instanceof TextFieldWidget && spawn.active) {
            spawn.onPress();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    private String namePrefix() {
        String prefix = this.prefix.getText();
        return prefix.endsWith("_") ? prefix : prefix + "_";
    }

    private String command(String action, int first, int last) {
        return "playerManager batch " + this.prefix.getText() + " " + first + " " + last + " " + action;
    }

    private void spawnBatch() {
        PlayerListScreen list = this.owner();
        if (!list.canUseBatchCommand("spawn")) {
            this.updatePreview();
            return;
        }
        int first = this.number(this.start);
        int last = this.number(this.end);
        String namePrefix = this.namePrefix().toLowerCase(Locale.ROOT);
        for (int number = Math.min(first, last); number <= Math.max(first, last); number++) {
            list.pendingBatchPlayers.add(namePrefix + number);
        }
        list.sendCommand(this.command("spawn", first, last));
        list.batchTotal = list.pendingBatchPlayers.size();
        list.batchRefreshTicks = 1300;
        list.batchInterval = 20;
        list.batchCountdown = 20;
        list.expandedGroups.add("");
        this.close();
        receiveGameMessage(list, Text.translatable("gui.org-player-controller.batch.spawn_submitted"));
    }

    private void confirmDrop() {
        PlayerListScreen list = this.owner();
        if (!list.canUseBatchCommand("drop")) {
            this.updatePreview();
            return;
        }
        int first = this.number(this.start);
        int last = this.number(this.end);
        String prefix = this.namePrefix();
        String command = this.command("drop", first, last);
        list.showConfirmation(confirmed -> {
            this.client.setScreen(this);
            if (confirmed && list.canUseBatchCommand("drop")) {
                list.sendCommand(command);
                receiveGameMessage(this, Text.translatable("gui.org-player-controller.batch.drop_submitted"));
            }
        }, Text.translatable("gui.org-player-controller.batch.drop"),
                Text.translatable("gui.org-player-controller.batch.drop_confirm",
                        prefix + Math.min(first, last), prefix + Math.max(first, last)));
    }

    @Override
    public void close() {
        this.client.setScreen(this.owner());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 126;
        int top = this.height / 2 - 50;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.textRenderer, this.title, left - PANEL_PADDING, top,
                left + 252 + PANEL_PADDING, top + 111);
        drawInset(context, left - PANEL_PADDING, top, left + 252 + PANEL_PADDING, top + 111);
        context.drawText(textRenderer, ui("batch.prefix"), left, top + 7, 0xFFDDDDDD, false);
        context.drawText(textRenderer, ui("batch.start"), left, top + 39, 0xFFDDDDDD, false);
        context.drawText(textRenderer, ui("batch.end"), left + 128, top + 39, 0xFFDDDDDD, false);
        int countX = left + 252 - textRenderer.getWidth(countLabel);
        context.drawText(textRenderer, shorten(textRenderer, preview.getString(), countX - left - 4),
                left, top + 74, previewColor, false);
        context.drawText(textRenderer, countLabel, countX, top + 74, ONLINE, false);
        super.render(context, mouseX, mouseY, delta);
        this.owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }
}
