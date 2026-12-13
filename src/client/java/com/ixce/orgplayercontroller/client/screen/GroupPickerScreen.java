package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import java.util.List;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class GroupPickerScreen extends ControllerScreen {
    private final Screen previous;
    private final String playerName;
    private List<String> currentGroups;
    private List<String> groups;
    private boolean hasRecord = true;
    private int page;
    private TextFieldWidget newGroup;

    GroupPickerScreen(PlayerListScreen list, Screen previous, PlayerRow player) {
        super(list, Text.translatable("gui.org-player-controller.group_picker_title", player.name()));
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
            this.clearAndInit();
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
            ButtonWidget choice = this.addDrawableChild(ButtonWidget.builder(
                    Text.literal(shorten(textRenderer, group, 246)).withColor(currentGroups.contains(group) ? 0x55FFFF : 0xFFFFFF), button -> this.setGroup(group))
                    .dimensions(left, top + 22 + (index - start) * BUTTON_ROW_STEP, 252, BUTTON_HEIGHT).build());
            choice.setTooltip(Tooltip.of(Text.literal(group)));
            choice.active = canSet && !this.currentGroups.equals(List.of(group));
        }

        ButtonWidget backPage = this.addDrawableChild(ButtonWidget.builder(Text.literal("<"), button -> this.changePage(-1))
                .dimensions(left, top + 102, 18, BUTTON_HEIGHT).build());
        backPage.active = this.page > 0;
        ButtonWidget nextPage = this.addDrawableChild(ButtonWidget.builder(Text.literal(">"), button -> this.changePage(1))
                .dimensions(left + 234, top + 102, 18, BUTTON_HEIGHT).build());
        nextPage.active = this.page + 1 < this.pageCount();

        Text newGroupLabel = Text.translatable("gui.org-player-controller.group_new_name");
        String draft = this.newGroup == null ? "" : this.newGroup.getText();
        this.newGroup = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                left, top + 122, 124, BUTTON_HEIGHT, newGroupLabel));
        this.newGroup.setMaxLength(64);
        this.newGroup.setPlaceholder(newGroupLabel);
        this.newGroup.setEditable(canSet);
        ButtonWidget apply = this.addDrawableChild(ButtonWidget.builder(
                Text.translatable("gui.org-player-controller.group_apply"), button -> this.setGroup(this.newGroup.getText().strip()))
                .dimensions(left + 128, top + 122, 124, BUTTON_HEIGHT).build());
        apply.active = false;
        this.newGroup.setChangedListener(value -> apply.active = canSet && !value.isBlank()
                && !this.currentGroups.equals(List.of(value.strip())));
        this.newGroup.setText(draft);

        ButtonWidget clear = this.addDrawableChild(ButtonWidget.builder(
                Text.translatable("gui.org-player-controller.group_clear"), button -> this.setGroup(null))
                .dimensions(left, top + 142, 124, BUTTON_HEIGHT).build());
        clear.active = canClear && !this.currentGroups.isEmpty();
        this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                .dimensions(left + 128, top + 142, 124, BUTTON_HEIGHT).build());
    }

    private int pageCount() {
        return Math.max(1, Math.ceilDiv(this.groups.size(), VISIBLE_ROWS));
    }

    private void changePage(int delta) {
        this.page += delta;
        this.clearAndInit();
    }

    private void setGroup(String group) {
        this.owner().sendCommand(group == null ? "opcGroup clear " + quote(this.playerName)
                : "opcGroup set " + quote(this.playerName) + " " + quote(group));
        this.close();
    }

    @Override
    public void close() {
        this.client.setScreen(this.previous);
        this.owner().refreshPlayers();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 126;
        int top = this.height / 2 - 82;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.textRenderer, this.title, left - PANEL_PADDING, top,
                left + 252 + PANEL_PADDING, top + 164);
        drawInset(context, left - PANEL_PADDING, top, left + 252 + PANEL_PADDING, top + 164);
        Text heading = !this.hasRecord ? Text.translatable("gui.org-player-controller.player_missing")
                : this.currentGroups.size() > 1 ? Text.translatable("gui.org-player-controller.group_replace_legacy")
                : this.currentGroups.isEmpty() ? Text.translatable("gui.org-player-controller.no_groups")
                : Text.translatable("gui.org-player-controller.groups", this.currentGroups.getFirst());
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(heading.getString(), 252),
                left, top + 7, 0xFFDDDDDD, false);
        if (this.groups.isEmpty() && this.hasRecord) {
            context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.group_browser_empty"),
                    left, top + 26, 0xFFDDDDDD, false);
        }
        context.drawCenteredTextWithShadow(this.textRenderer, (this.page + 1) + "/" + this.pageCount(),
                this.width / 2, top + 106, 0xFFDDDDDD);
        super.render(context, mouseX, mouseY, delta);
    }
}
