package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class GroupBrowserScreen extends ControllerScreen {
    private String group;
    private List<PlayerRow> members = List.of();
    private String renameDraft = "";
    private String pendingName;
    private String pendingFrom;
    private boolean submitted;
    private int groupPage;
    private int memberPage;
    private int groupPages;
    private int memberPages;

    GroupBrowserScreen(PlayerListScreen list) {
        super(list, Text.translatable("gui.org-player-controller.group_browser_title"));
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 102;
        int top = this.height / 2 - 90;
        Map<String, Integer> counts = new TreeMap<>();
        for (PlayerRow player : owner().allPlayers) {
            for (String name : player.groups()) {
                counts.merge(name, 1, Integer::sum);
            }
        }
        List<String> groups = List.copyOf(counts.keySet());
        if (this.pendingName != null && counts.containsKey(this.pendingName) && !counts.containsKey(this.pendingFrom)) {
            owner().renamed(pendingFrom, pendingName);
            this.group = this.pendingName;
            this.pendingName = null;
            this.renameDraft = "";
            this.groupPage = groups.indexOf(this.group) / VISIBLE_ROWS;
            this.memberPage = 0;
        } else if (this.group == null || !counts.containsKey(this.group)) {
            this.group = groups.isEmpty() ? null : groups.getFirst();
            this.memberPage = 0;
        }
        this.members = this.group == null ? List.of() : owner().allPlayers.stream()
                .filter(player -> player.groups().contains(this.group)).toList();
        this.groupPages = Math.max(1, Math.ceilDiv(groups.size(), VISIBLE_ROWS));
        this.memberPages = Math.max(1, Math.ceilDiv(this.members.size(), VISIBLE_ROWS));
        this.groupPage = Math.min(this.groupPage, this.groupPages - 1);
        this.memberPage = Math.min(this.memberPage, this.memberPages - 1);

        int start = this.groupPage * VISIBLE_ROWS;
        for (int index = start; index < Math.min(start + VISIBLE_ROWS, groups.size()); index++) {
            String name = groups.get(index);
            String count = " (" + counts.get(name) + ")";
            String label = this.textRenderer.trimToWidth(name, 69 - this.textRenderer.getWidth(count)) + count;
            ButtonWidget row = this.addDrawableChild(new ButtonWidget(
                    left + 2, top + 24 + (index - start) * BUTTON_ROW_STEP, 72, BUTTON_HEIGHT,
                    Text.literal(label), button -> {
                        if (!name.equals(this.group)) {
                            this.group = name;
                            this.renameDraft = "";
                            this.memberPage = 0;
                            this.clearAndInit();
                        }
                    }, narration -> narration.get()) {
                @Override
                public boolean isSelected() {
                    return this.isHovered();
                }
            });
            row.setTooltip(Tooltip.of(Text.literal(name)));
        }
        this.addPager(left + 2, left + 74, top + 104, this.groupPage, this.groupPages, delta -> this.groupPage += delta);
        this.addPager(left + 80 + FRAME_MARGIN + PANEL_PADDING, left + 208 - PANEL_PADDING, top + 104, this.memberPage, this.memberPages, delta -> this.memberPage += delta);

        boolean ready = !submitted && pendingName == null;
        var connection = this.client.getNetworkHandler();
        var batch = connection == null ? null : connection.getCommandDispatcher().getRoot().getChild("opcGroup");
        ButtonWidget spawn = this.addDrawableChild(ButtonWidget.builder(
                Text.translatable("gui.org-player-controller.group_spawn"), button -> this.runBatch("spawn")
        ).dimensions(left + 70, top + 135, 64, BUTTON_HEIGHT).build());
        spawn.active = ready && batch != null && batch.getChild("spawn") != null
                && this.members.stream().anyMatch(player -> !player.online());
        ButtonWidget disconnect = this.addDrawableChild(ButtonWidget.builder(
                Text.translatable("gui.org-player-controller.group_disconnect"), button -> this.runBatch("disconnect")
        ).dimensions(left + 138, top + 135, 64, BUTTON_HEIGHT).build());
        disconnect.active = ready && batch != null && batch.getChild("disconnect") != null
                && this.members.stream().anyMatch(player -> player.online() && player.fake());
        ButtonWidget show = this.addDrawableChild(ButtonWidget.builder(
                Text.translatable("gui.org-player-controller.group_show_list"), button -> {
                    PlayerListScreen list = owner();
                    list.search = this.group;
                    list.expandedGroups.add(this.group);
                    list.selectedGroupFilter = this.group;
                    list.firstRow = 0;
                    this.close();
                }).dimensions(left + 2, top + 135, 64, BUTTON_HEIGHT).build());
        show.active = this.group != null;
        Text renameLabel = Text.translatable("gui.org-player-controller.rename_group");
        TextFieldWidget newName = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                left + 2, top + 155, 132, 16, renameLabel));
        newName.setMaxLength(64);
        newName.setPlaceholder(Text.translatable("gui.org-player-controller.rename_placeholder"));
        newName.setText(this.renameDraft);
        ButtonWidget rename = this.addDrawableChild(ButtonWidget.builder(renameLabel, button -> {
            this.pendingName = this.renameDraft.strip();
            this.pendingFrom = this.group;
            owner().requestRename(this.group, this.pendingName);
            button.active = false;
        }).dimensions(left + 138, top + 155, 64, BUTTON_HEIGHT).build());
        rename.active = owner().permitted(rename, "opcRenameGroup") && ready && this.group != null && !this.renameDraft.isBlank();
        newName.setChangedListener(value -> {
            this.renameDraft = value;
            rename.active = owner().permitted(rename, "opcRenameGroup") && owner().refreshTicks == 0 && this.group != null && !value.isBlank();
        });
        this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                .dimensions(left + 70, top + 175, 64, BUTTON_HEIGHT).build());
    }

    private void addPager(int left, int right, int y, int page, int pages, java.util.function.IntConsumer move) {
        ButtonWidget previous = this.addDrawableChild(ButtonWidget.builder(Text.literal("<"), button -> {
            move.accept(-1);
            this.clearAndInit();
        }).dimensions(left, y, 18, BUTTON_HEIGHT).build());
        previous.active = page > 0;
        ButtonWidget next = this.addDrawableChild(ButtonWidget.builder(Text.literal(">"), button -> {
            move.accept(1);
            this.clearAndInit();
        }).dimensions(right - 18, y, 18, BUTTON_HEIGHT).build());
        next.active = page + 1 < pages;
    }

    private void runBatch(String action) {
        submitted = true;
        owner().sendCommand("opcGroup " + action + " " + quote(this.group));
        this.clearAndInit();
    }

    boolean waiting() {
        return submitted || pendingName != null;
    }

    void updateMembers() {
        submitted = false;
        this.clearAndInit();
        if (pendingName != null && owner().refreshTicks == 0) {
            pendingName = null;
            this.clearAndInit();
        }
    }

    @Override
    public void close() {
        this.client.setScreen(owner());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 102;
        int top = this.height / 2 - 90;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.textRenderer, this.title, left - 4, top, left + 208, top + 197);
        drawInset(context, left - 4, top, left + 80, top + 126);
        int memberPaneLeft = left + 80 + FRAME_MARGIN;
        int memberPaneRight = left + 208;
        int memberLeft = memberPaneLeft + PANEL_PADDING;
        int memberRight = memberPaneRight - PANEL_PADDING;
        drawInset(context, memberPaneLeft, top, memberPaneRight, top + 126);
        drawInset(context, left - 4, top + 126 + FRAME_MARGIN, left + 208, top + 197);
        context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.group_browser"),
                left + 2, top + 7, 0xFFDDDDDD, false);
        Text heading = this.group == null
                ? Text.translatable("gui.org-player-controller.group_browser_empty")
                : Text.translatable("gui.org-player-controller.group_members_title", this.group);
        context.drawText(this.textRenderer, this.textRenderer.trimToWidth(heading.getString(), memberRight - memberLeft),
                memberLeft, top + 7, 0xFFDDDDDD, false);
        int start = this.memberPage * VISIBLE_ROWS;
        for (int index = start; index < Math.min(start + VISIBLE_ROWS, this.members.size()); index++) {
            PlayerRow player = this.members.get(index);
            int y = top + 24 + (index - start) * BUTTON_ROW_STEP;
            context.fill(memberLeft, y, memberRight, y + 15, 0xFF414141);
            context.fill(memberLeft, y + 14, memberRight, y + 15, 0xFF727278);
            owner().drawHead(context, player, memberLeft + 3, y + 1, 12);
            Text status = filterLabel(player.online() ? Filter.ONLINE : Filter.OFFLINE);
            int statusX = memberRight - 3 - this.textRenderer.getWidth(status);
            int nameX = memberLeft + 18;
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(player.name(), statusX - nameX - 3),
                    nameX, y + 3, 0xFFFFFFFF, true);
            context.drawText(this.textRenderer, status,
                    statusX, y + 3, player.online() ? 0xFF77E354 : 0xFFDDDDDD, true);
        }
        context.drawCenteredTextWithShadow(this.textRenderer, (this.groupPage + 1) + "/" + this.groupPages,
                left + 38, top + 108, 0xFFDDDDDD);
        context.drawCenteredTextWithShadow(this.textRenderer, (this.memberPage + 1) + "/" + this.memberPages,
                left + 145, top + 108, 0xFFDDDDDD);
        super.render(context, mouseX, mouseY, delta);
        owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }
}
