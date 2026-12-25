package com.ixce.orgplayercontroller.client.screen;

import com.mojang.brigadier.StringReader;
import com.ixce.orgplayercontroller.ControllerLogic;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class BatchPlayerScreen extends ControllerScreen {
    private ControllerEditBox prefix;
    private ControllerEditBox start;
    private ControllerEditBox end;
    private Button spawn;
    private Button drop;
    private Component preview = Component.empty();
    private Component countLabel = Component.empty();
    private int previewColor;

    BatchPlayerScreen(PlayerListScreen list) {
        super(list, Component.translatable("gui.org-player-controller.batch.open"));
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 126;
        int top = this.height / 2 - 50;
        this.prefix = this.addField(this.prefix, left, top + 19, 252,
                FriendlyByteBuf.MAX_STRING_LENGTH - 64, "prefix");
        boolean firstOpen = this.start == null;
        this.start = this.addField(this.start, left, top + 51, 124, 10, "start");
        this.end = this.addField(this.end, left + 128, top + 51, 124, 10, "end");
        if (firstOpen) this.start.setValue("1");
        this.start.setTextPredicate(value -> value.matches("[0-9]*"));
        this.end.setTextPredicate(value -> value.matches("[0-9]*"));
        this.spawn = this.addRenderableWidget(Button.builder(Component.translatable("gui.org-player-controller.batch.spawn"),
                button -> this.spawnBatch()).bounds(left, top + 89, 82, BUTTON_HEIGHT).build());
        this.spawn.setTooltip(Tooltip.create(Component.translatable("gui.org-player-controller.batch.spawn_location")));
        this.drop = this.addRenderableWidget(Button.builder(Component.translatable("gui.org-player-controller.batch.drop"),
                button -> this.confirmDrop()).bounds(left + 85, top + 89, 82, BUTTON_HEIGHT).build());
        this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> this.onClose())
                .bounds(left + 170, top + 89, 82, BUTTON_HEIGHT).build());
        this.drop.setTooltip(Tooltip.create(ui("batch.risk")));
        this.setInitialFocus(this.prefix);
        this.prefix.setResponder(value -> this.updatePreview());
        this.start.setResponder(value -> this.updatePreview());
        this.end.setResponder(value -> this.updatePreview());
        this.updatePreview();
    }

    private ControllerEditBox addField(ControllerEditBox previous, int x, int y, int width, int maxLength, String key) {
        Component label = Component.translatable("gui.org-player-controller.batch." + key);
        ControllerEditBox field = this.addRenderableWidget(new ControllerEditBox(this.font,
                x, y, width, BUTTON_HEIGHT, label));
        field.setMaxLength(maxLength);
        if (key.equals("prefix")) field.setHint(ui("batch.example"));
        if (previous != null) {
            field.setValue(previous.getValue());
        }
        return field;
    }

    private int number(ControllerEditBox field) {
        String value = field.getValue();
        long number = value.isEmpty() ? 0 : Long.parseLong(value);
        return number <= MAX_BATCH_NUMBER ? (int) number : 0;
    }

    void updatePreview() {
        int first = this.number(this.start);
        int last = this.number(this.end);
        int count = Math.abs(last - first) + 1;
        boolean numbersEntered = !this.start.getValue().isEmpty() && !this.end.getValue().isEmpty();
        boolean prefixValid = this.prefix.getValue().chars()
                .allMatch(c -> StringReader.isAllowedInUnquotedString((char) c));
        var server = owner().game().getSingleplayerServer();
        int limit = server != null && server.getPort() < 0 ? 40 : 16;
        boolean fits = ControllerLogic.fitsName(prefix.getValue(), Math.max(first, last), limit);
        boolean valid = fits && prefixValid && numbersEntered && first > 0 && last > 0 && count <= MAX_BATCH_SIZE
                && !this.prefix.getValue().isEmpty();
        boolean canSpawn = this.owner().canUseBatchCommand("spawn");
        boolean canDrop = this.owner().canUseBatchCommand("drop");
        this.spawn.active = valid && canSpawn;
        this.drop.active = valid && canDrop;
        countLabel = Component.empty();
        previewColor = ERROR;
        if (!canSpawn && !canDrop) {
            this.preview = Component.translatable("gui.org-player-controller.batch.unavailable");
        } else if (!prefixValid) {
            preview = ui("batch.invalid_prefix");
        } else if ((!start.getValue().isEmpty() && first == 0) || (!end.getValue().isEmpty() && last == 0)) {
            this.preview = Component.translatable("gui.org-player-controller.batch.invalid_range", MAX_BATCH_NUMBER);
        } else if (numbersEntered && count > MAX_BATCH_SIZE) {
            this.preview = Component.translatable("gui.org-player-controller.batch.limit", MAX_BATCH_SIZE);
        } else if (numbersEntered && !fits) {
            preview = ui("batch.name_length", limit);
        } else if (valid) {
            String prefix = this.namePrefix();
            this.preview = Component.literal(prefix + Math.min(first, last) + " ~ " + prefix + Math.max(first, last));
            countLabel = ui("batch.count", count);
            previewColor = 0xFFFFFFFF;
        } else if (numbersEntered) {
            preview = ui("batch.missing");
            previewColor = WARNING;
        } else {
            this.preview = Component.empty();
        }
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        int key = event.key();
        if ((key == com.mojang.blaze3d.platform.InputConstants.KEY_RETURN || key == com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER)
                && getFocused() instanceof ControllerEditBox && spawn.active) {
            spawn.onPress(event);
            return true;
        }
        return super.keyPressed(event);
    }

    private String namePrefix() {
        String prefix = this.prefix.getValue();
        return prefix.endsWith("_") ? prefix : prefix + "_";
    }

    private String command(String action, int first, int last) {
        return "playerManager batch " + this.prefix.getValue() + " " + first + " " + last + " " + action;
    }

    private void spawnBatch() {
        PlayerListScreen list = this.owner();
        if (!list.canUseBatchCommand("spawn")) {
            this.updatePreview();
            return;
        }
        int first = this.number(this.start);
        int last = this.number(this.end);
        list.sendCommand(this.command("spawn", first, last));
        list.trackBatch(new ControllerLogic.Batch(namePrefix(), first, last));
        this.onClose();
        receiveGameMessage(list, Component.translatable("gui.org-player-controller.batch.spawn_submitted"));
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
            ScreenCompat.open(this.minecraft, this);
            if (confirmed && list.canUseBatchCommand("drop")) {
                list.sendCommand(command);
                receiveGameMessage(this, Component.translatable("gui.org-player-controller.batch.drop_submitted"));
            }
        }, Component.translatable("gui.org-player-controller.batch.drop"),
                Component.translatable("gui.org-player-controller.batch.drop_confirm",
                        prefix + Math.min(first, last), prefix + Math.max(first, last)));
    }

    @Override
    public void onClose() {
        ScreenCompat.open(this.minecraft, this.owner());
    }

    @Override
    protected void drawPanel(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 126;
        int top = this.height / 2 - 50;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.font, this.title, left - PANEL_PADDING, top,
                left + 252 + PANEL_PADDING, top + 111);
        drawInset(context, left - PANEL_PADDING, top, left + 252 + PANEL_PADDING, top + 111);
        context.text(font, ui("batch.prefix"), left, top + 7, 0xFFDDDDDD, false);
        context.text(font, ui("batch.start"), left, top + 39, 0xFFDDDDDD, false);
        context.text(font, ui("batch.end"), left + 128, top + 39, 0xFFDDDDDD, false);
        int countX = left + 252 - font.width(countLabel);
        context.text(font, shorten(font, preview.getString(), countX - left - 4),
                left, top + 74, previewColor, false);
        context.text(font, countLabel, countX, top + 74, ONLINE, false);
        super.drawPanel(context, mouseX, mouseY, delta);
        this.owner().drawOperationMessages(context, this.font, this.width, this.height - 3);
    }
}
