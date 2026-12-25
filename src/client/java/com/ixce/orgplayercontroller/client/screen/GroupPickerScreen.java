package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class GroupPickerScreen extends ControllerScreen {
    private final Screen previous;
    private final String playerName;
    private List<String> currentGroups;
    private List<String> groups;
    private boolean hasRecord = true;
    private int page;
    private EditBox newGroup;

    GroupPickerScreen(PlayerListScreen list, Screen previous, PlayerRow player) {
        super(list, Component.translatable("gui.org-player-controller.group_picker_title", player.name()));
        this.previous = previous;
        this.playerName = player.name();
        this.hasRecord = !player.occupied();
        this.currentGroups = player.groups();
        this.groups = this.groupNames(this.owner().allPlayers);
    }

    private List<String> groupNames(List<PlayerRow> players) {
        return players.stream().flatMap(player -> player.groups().stream()).distinct().sorted().toList();
    }

    void updateGroups(List<PlayerRow> snapshot) {
        PlayerRow player = snapshot.stream().filter(row -> row.name().equalsIgnoreCase(this.playerName))
                .filter(row -> row.saved() && !row.occupied()).findFirst().orElse(null);
        List<String> updated = player == null ? List.of() : player.groups();
        List<String> available = this.groupNames(snapshot);
        if (this.hasRecord != (player != null) || !this.currentGroups.equals(updated) || !this.groups.equals(available)) {
            this.hasRecord = player != null;
            this.currentGroups = updated;
            this.groups = available;
            this.rebuildWidgets();
        }
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 126;
        int top = this.height / 2 - 82;
        boolean canClear = this.hasRecord && this.owner().canUseCommand("opcGroup", "clear");
        boolean canSet = this.hasRecord && this.owner().canUseCommand("opcGroup", "set")
                && (this.currentGroups.isEmpty() || canClear);
        this.page = Math.min(this.page, this.pageCount() - 1);
        int start = this.page * VISIBLE_ROWS;
        for (int index = start; index < Math.min(start + VISIBLE_ROWS, this.groups.size()); index++) {
            String group = this.groups.get(index);
            Button choice = this.addRenderableWidget(Button.builder(
                    Component.literal(shorten(font, group, 246)).withColor(currentGroups.contains(group) ? 0x55FFFF : 0xFFFFFF), button -> this.setGroup(group))
                    .bounds(left, top + 22 + (index - start) * BUTTON_ROW_STEP, 252, BUTTON_HEIGHT).build());
            choice.setTooltip(Tooltip.create(Component.literal(group)));
            choice.active = canSet && !this.currentGroups.equals(List.of(group));
        }

        Button backPage = this.addRenderableWidget(Button.builder(Component.literal("<"), button -> this.changePage(-1))
                .bounds(left, top + 102, 18, BUTTON_HEIGHT).build());
        backPage.active = this.page > 0;
        Button nextPage = this.addRenderableWidget(Button.builder(Component.literal(">"), button -> this.changePage(1))
                .bounds(left + 234, top + 102, 18, BUTTON_HEIGHT).build());
        nextPage.active = this.page + 1 < this.pageCount();

        Component newGroupLabel = Component.translatable("gui.org-player-controller.group_new_name");
        String draft = this.newGroup == null ? "" : this.newGroup.getValue();
        this.newGroup = this.addRenderableWidget(new EditBox(this.font,
                left, top + 122, 124, BUTTON_HEIGHT, newGroupLabel));
        this.newGroup.setMaxLength(64);
        this.newGroup.setHint(newGroupLabel);
        this.newGroup.setEditable(canSet);
        Button apply = this.addRenderableWidget(Button.builder(
                Component.translatable("gui.org-player-controller.group_apply"), button -> this.setGroup(this.newGroup.getValue().strip()))
                .bounds(left + 128, top + 122, 124, BUTTON_HEIGHT).build());
        apply.active = false;
        this.newGroup.setResponder(value -> apply.active = canSet && !value.isBlank()
                && !this.currentGroups.equals(List.of(value.strip())));
        this.newGroup.setValue(draft);

        Button clear = this.addRenderableWidget(Button.builder(
                Component.translatable("gui.org-player-controller.group_clear"), button -> this.setGroup(null))
                .bounds(left, top + 142, 124, BUTTON_HEIGHT).build());
        clear.active = canClear && !this.currentGroups.isEmpty();
        this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> this.onClose())
                .bounds(left + 128, top + 142, 124, BUTTON_HEIGHT).build());
    }

    private int pageCount() {
        return Math.max(1, Math.ceilDiv(this.groups.size(), VISIBLE_ROWS));
    }

    private void changePage(int delta) {
        this.page += delta;
        this.rebuildWidgets();
    }

    private void setGroup(String group) {
        this.owner().sendCommand(group == null ? "opcGroup clear " + quote(this.playerName)
                : "opcGroup set " + quote(this.playerName) + " " + quote(group));
        this.onClose();
    }

    @Override
    public void onClose() {
        owner().returnTo(this.previous);
        this.owner().refreshPlayers();
    }

    @Override
    protected void drawPanel(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 126;
        int top = this.height / 2 - 82;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.font, this.title, left - PANEL_PADDING, top,
                left + 252 + PANEL_PADDING, top + 164);
        drawInset(context, left - PANEL_PADDING, top, left + 252 + PANEL_PADDING, top + 164);
        Component heading = !this.hasRecord ? Component.translatable("gui.org-player-controller.player_missing")
                : this.currentGroups.size() > 1 ? Component.translatable("gui.org-player-controller.group_replace_legacy")
                : this.currentGroups.isEmpty() ? Component.translatable("gui.org-player-controller.no_groups")
                : Component.translatable("gui.org-player-controller.groups", this.currentGroups.getFirst());
        context.text(this.font, this.font.plainSubstrByWidth(heading.getString(), 252),
                left, top + 7, 0xFFDDDDDD, false);
        if (this.groups.isEmpty() && this.hasRecord) {
            context.text(this.font, Component.translatable("gui.org-player-controller.group_browser_empty"),
                    left, top + 26, 0xFFDDDDDD, false);
        }
        context.centeredText(this.font, (this.page + 1) + "/" + this.pageCount(),
                this.width / 2, top + 106, 0xFFDDDDDD);
        super.drawPanel(context, mouseX, mouseY, delta);
    }
}
