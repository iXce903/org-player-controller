package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerLocation;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class PlayerDetailsScreen extends ControllerScreen {
    private static final int HEADER_EXTRA_HEIGHT = 7;
    PlayerRow player;
    private String draft;
    private boolean loading;
    private String failure;

    void awaitRefresh() {
        failure = null;
        playerMissing = false;
        loading = true;
    }

    void failed(String status) {
        awaitRefresh();
        failure = status;
        rebuildControls();
    }
    private final String nameArgument;
    private boolean playerMissing;

    PlayerDetailsScreen(PlayerListScreen list, PlayerRow player) {
        super(list, Component.literal(player.name()));
        this.player = player;
        this.loading = player.location() == null && !player.occupied();
        this.nameArgument = StringArgumentType.escapeIfRequired(player.name());
    }

    @Override
    String targetName() {
        return player.name();
    }

    @Override
    protected void init() {
        this.buildControls(this::addRenderableWidget, this.font,
                this.width / 2 - 130, this.height / 2 - 96);
    }

    void buildControls(Consumer<AbstractWidget> addWidget,
                               Font renderer, int left, int top) {
        top += HEADER_EXTRA_HEIGHT;
        if (this.playerMissing || player.occupied() || loading) {
            this.addBackButton(addWidget, left, top);
            return;
        }
        Button session = Button.builder(Component.translatable(this.player.online()
                ? "gui.org-player-controller.disconnect" : "gui.org-player-controller.spawn"), button ->
                owner().sendCommand(this.player.online() ? "player " + this.nameArgument + " kill"
                        : "playerManager spawn " + this.nameArgument)
        ).bounds(left + 2, top + 40, 80, BUTTON_HEIGHT).build();
        addWidget.accept(session);
        session.active = player.online() ? player.fake() && owner().permitted(session, "player", "player", "kill")
                : owner().permitted(session, "playerManager", "spawn");
        Button recordButton = Button.builder(Component.translatable(this.player.saved()
                ? "gui.org-player-controller.remove" : "gui.org-player-controller.save"), button -> {
            if (this.player.saved()) {
                owner().confirmRemove(this, this.player);
            } else {
                owner().sendCommand("playerManager save " + this.nameArgument);
            }
        }).bounds(left + 2, top + footerOffset(), 96, BUTTON_HEIGHT).build();
        if (player.saved()) recordButton.setMessage(ui("remove").copy().withColor(0xFF5555));
        recordButton.active = owner().permitted(recordButton, "playerManager", player.saved() ? "remove" : "save");
        addWidget.accept(recordButton);
        Button schedule = Button.builder(Component.translatable("gui.org-player-controller.schedule.open"),
                button -> {
                    var client = owner().game();
                    ScreenCompat.open(client, new ScheduleScreen(owner(), ScreenCompat.current(minecraft), this.player));
                }).bounds(left + 178, top + 40, 80, BUTTON_HEIGHT).build();
        schedule.active = owner().permitted(schedule, "playerManager", "schedule", "list");
        addWidget.accept(schedule);
        Button control = Button.builder(Component.translatable("gui.org-player-controller.control.open"),
                button -> {
                    var client = owner().game();
                    ScreenCompat.open(client, new PlayerControlScreen(owner(), ScreenCompat.current(minecraft), this.player));
                }).bounds(left + 90, top + 40, 80, BUTTON_HEIGHT).build();
        control.active = player.online() && player.fake() && owner().permitted(control, "player", "player");
        addWidget.accept(control);

        if (!this.player.saved()) {
            this.addBackButton(addWidget, left, top);
            return;
        }
        Component autoLoginLabel = Component.translatable(this.player.autoLogin()
                ? "gui.org-player-controller.autologin.on" : "gui.org-player-controller.autologin.off");
        Button auto = Button.builder(autoLoginLabel, button ->
                owner().sendCommand("playerManager autologin " + this.nameArgument
                        + " " + !this.player.autoLogin())
        ).bounds(left + 2, top + 60, 80, BUTTON_HEIGHT).build();
        auto.active = owner().permitted(auto, "playerManager", "autologin");
        addWidget.accept(auto);

        Button modify = Button.builder(Component.translatable("gui.org-player-controller.modify"),
                button -> {
                    var client = owner().game();
                    ScreenCompat.open(client, new ModifyScreen(owner(), ScreenCompat.current(minecraft), this.player));
                }).bounds(left + 90, top + 60, 80, BUTTON_HEIGHT).build();
        modify.active = owner().permitted(modify, "playerManager", "modify", "name", "startup");
        addWidget.accept(modify);

        Button updateRecord = Button.builder(Component.translatable("gui.org-player-controller.resave"),
                button -> owner().sendCommand("playerManager modify " + this.nameArgument + " resave")
        ).bounds(left + 178, top + 60, 80, BUTTON_HEIGHT).build();
        updateRecord.active = player.online() && player.fake() && owner().permitted(updateRecord, "playerManager", "modify", "name", "resave");
        addWidget.accept(updateRecord);

        Component commentLabel = Component.translatable("gui.org-player-controller.comment");
        EditBox comment = new EditBox(renderer,
                left + 2, top + 110, 168, BUTTON_HEIGHT, commentLabel);
        addWidget.accept(comment);
        comment.setMaxLength(Math.max(FriendlyByteBuf.MAX_STRING_LENGTH, this.player.comment().length()));
        comment.setHint(commentLabel.copy().withColor(0xAAAAAA));
        Button saveComment = Button.builder(Component.translatable("gui.org-player-controller.save_comment"),
                button -> owner().sendCommand(this.commentCommand(comment.getValue())))
                .bounds(left + 178, top + 110, 80, BUTTON_HEIGHT).build();
        addWidget.accept(saveComment);
        boolean canComment = owner().permitted(saveComment, "playerManager", "modify", "name", "comment");
        comment.setEditable(canComment);
        comment.setResponder(value -> {
            draft = value.equals(player.comment()) ? null : value;
            saveComment.active = canComment && this.commentCommand(value).length() <= FriendlyByteBuf.MAX_STRING_LENGTH;
            if (canComment) saveComment.setTooltip(saveComment.active ? null : Tooltip.create(Component.translatable("gui.org-player-controller.comment_too_long")));
        });
        comment.setValue(draft == null ? player.comment() : draft);

        Button changeGroup = Button.builder(Component.translatable("gui.org-player-controller.group_picker"), button -> {
            var client = this.owner().game();
            ScreenCompat.open(client, new GroupPickerScreen(owner(), ScreenCompat.current(minecraft), this.player));
            this.owner().refreshPlayers();
        }).bounds(left + 178, top + 90, 80, BUTTON_HEIGHT).build();
        changeGroup.active = this.owner().canUseCommand("opcGroup", "set") || this.owner().permitted(changeGroup, "opcGroup", "clear");
        addWidget.accept(changeGroup);

        this.addBackButton(addWidget, left, top);
    }

    private String commentCommand(String value) {
        return "playerManager modify " + this.nameArgument + " comment " + quote(value);
    }

    private int footerOffset() {
        if (owner().selectedDetails == this && owner().isSplit()) return 179;
        return player.saved() && !playerMissing && !player.occupied() && !loading ? 140 : 60;
    }

    private void addBackButton(Consumer<AbstractWidget> addWidget,
                               int left, int top) {
        addWidget.accept(Button.builder(Component.translatable("gui.back"),
                button -> {
                    if (owner().selectedDetails == this && owner().isSplit()) {
                        owner().selectedDetails = null;
                        clearRememberedPlayer();
                        owner().rebuild();
                    } else onClose();
                }).bounds(left + 178, top + footerOffset(), 80, BUTTON_HEIGHT).build());
    }

    void updatePlayer(List<PlayerRow> snapshot) {
        PlayerRow updated = snapshot.stream()
                .filter(row -> row.name().equalsIgnoreCase(this.player.name()))
                .findFirst().orElse(null);
        failure = null;
        if (updated == null) {
            if (!this.playerMissing) {
                this.playerMissing = true;
                this.rebuildControls();
            }
        } else if (!loading && !this.playerMissing && updated.withoutLocation().equals(this.player.withoutLocation())) {
            this.player = updated;
        } else {
            this.playerMissing = false;
            loading = false;
            if (updated.comment().equals(draft)) draft = null;
            this.player = updated;
            this.rebuildControls();
        }
    }

    private void rebuildControls() {
        if (owner().selectedDetails == this && ScreenCompat.current(owner().game()) == owner()) {
            owner().rebuild();
        } else if (ScreenCompat.current(owner().game()) == this) {
            this.rebuildWidgets();
        }
    }

    @Override
    public void onClose() {
        ScreenCompat.open(this.minecraft, owner());
    }

    @Override
    protected void drawPanel(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 130;
        int top = this.height / 2 - 96;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        this.drawDetails(context, this.font, left, top, false);
        super.drawPanel(context, mouseX, mouseY, delta);
        owner().drawOperationMessages(context, this.font, this.width, this.height - 3);
    }

    private int panelHeight() {
        if (this.playerMissing || !this.player.saved() || loading || player.occupied()) {
            return HEADER_EXTRA_HEIGHT + 60 + BUTTON_HEIGHT + PANEL_PADDING;
        }
        return HEADER_EXTRA_HEIGHT + 140 + BUTTON_HEIGHT + PANEL_PADDING;
    }

    void drawDetails(GuiGraphicsExtractor context, Font renderer,
                             int left, int top, boolean split) {
        if (!split) {
            drawWindow(context, renderer, this.title, left + 2 - PANEL_PADDING, top, left + 258 + PANEL_PADDING, top + this.panelHeight());
            drawInset(context, left + 2 - PANEL_PADDING, top, left + 258 + PANEL_PADDING, top + this.panelHeight());
        }
        context.fill(left, top + 3, left + 260, top + 36 + HEADER_EXTRA_HEIGHT, 0xFF424246);
        owner().drawHead(context, this.player, left + 3, top + 7, 24);
        int titleWidth = 221;
        if (!this.playerMissing && this.player.location() != null) {
            PlayerLocation location = this.player.location();
            Component dimension = switch (location.dimension()) {
                case "minecraft:overworld" -> Component.translatable("gui.org-player-controller.dimension.overworld");
                case "minecraft:the_nether" -> Component.translatable("gui.org-player-controller.dimension.nether");
                case "minecraft:the_end" -> Component.translatable("gui.org-player-controller.dimension.end");
                default -> Component.translatableWithFallback("dimension." + location.dimension().replace(':', '.'),
                        location.dimension());
            };
            Component position = Component.translatable("gui.org-player-controller.coordinates",
                    dimension, location.x(), location.y(), location.z());
            String label = renderer.plainSubstrByWidth(position.getString(), 152);
            int labelWidth = renderer.width(label);
            context.text(renderer, label, left + 257 - labelWidth, top + 8, 0xFFDDDDDD, true);
            titleWidth -= labelWidth + 6;
        }
        var health = this.player.health();
        Component healthLabel = !this.playerMissing && this.player.online() && health != null
                ? Component.translatable("gui.org-player-controller.health",
                        String.format(Locale.ROOT, "%.1f", health.current()),
                        String.format(Locale.ROOT, "%.1f", health.maximum()))
                : null;
        Component status = failure != null ? Component.translatable("screen.org-player-controller.list." + failure)
                : this.playerMissing ? Component.translatable("gui.org-player-controller.player_missing")
                : player.occupied() ? Component.translatable("gui.org-player-controller.occupied")
                : loading ? Component.translatable("screen.org-player-controller.list.loading")
                : filterLabel(this.player.online() ? Filter.ONLINE : Filter.OFFLINE);
        int statusWidth = renderer.width(status) + 6;
        String name = shorten(renderer, this.title.getString(), Math.max(0, titleWidth - statusWidth));
        context.text(renderer, name, left + 34, top + 8, 0xFFFFFFFF, true);
        int statusOffset = renderer.width(name) + 6;
        context.text(renderer, renderer.plainSubstrByWidth(status.getString(), Math.max(0, titleWidth - statusOffset)),
                left + 34 + statusOffset, top + 8,
                failure != null || playerMissing || player.occupied() ? WARNING : loading || !player.online() ? MUTED : ONLINE, true);

        int x = left + 34;
        int right = left + 257;
        if (healthLabel != null) {
            right -= renderer.width(healthLabel);
            context.text(renderer, healthLabel, right, top + 21, 0xFFFFAAAA, false);
            right -= 6;
        }
        String comment = this.playerMissing ? "" : this.player.comment();
        if (!comment.isBlank()) {
            int available = Math.max(0, right - x);
            int ellipsisWidth = renderer.width("…");
            if (renderer.width(comment) > available) {
                comment = available < ellipsisWidth ? "" : renderer.plainSubstrByWidth(comment, available - ellipsisWidth) + "…";
            }
            context.text(renderer, comment, x, top + 21, 0xFFDDDDDD, false);
        }
        var control = this.player.control();
        boolean showControl = !this.playerMissing && this.player.online() && control != null;
        Component saved = ui(player.saved() ? "saved" : "unsaved");
        int savedX = left + 257 - renderer.width(saved);
        if (!playerMissing && !loading && !player.occupied()) {
            context.text(renderer, saved, savedX, top + 32, player.saved() ? ACCENT : MUTED, false);
        }
        if (showControl) {
            List<String> labels = new ArrayList<>();
            if (control.attackInterval() > 0) {
                labels.add(Component.translatable(control.running("attack")
                        ? "gui.org-player-controller.control.attack"
                        : "gui.org-player-controller.control.attack_ticks", control.attackInterval()).getString());
            }
            if (control.useInterval() > 0) {
                labels.add(Component.translatable(control.running("use")
                        ? "gui.org-player-controller.control.use"
                        : "gui.org-player-controller.control.use_ticks", control.useInterval()).getString());
            }
            if (control.sneaking()) {
                labels.add(Component.translatable("gui.org-player-controller.control.sneak").getString());
            }
            if (control.forward() != 0) labels.add(ui(control.forward() > 0 ? "control.forward" : "control.backward").getString());
            if (control.strafe() != 0) labels.add(ui(control.strafe() > 0 ? "control.left" : "control.right").getString());
            String action = labels.isEmpty() ? Component.translatable("gui.org-player-controller.control.idle").getString()
                    : String.join(" · ", labels);
            context.text(renderer, shorten(renderer, action, savedX - x - 4),
                    x, top + 32, 0xFFDDDDDD, false);
        }
        if (this.player.saved() && !this.playerMissing && !player.occupied() && !loading) {
            context.fill(left + 2, top + 89, left + 258, top + 90, 0xFF696969);
            int divider = top + HEADER_EXTRA_HEIGHT + footerOffset() - 6;
            context.fill(left + 2, divider, left + 258, divider + 1, 0xFF696969);
            Component groupLabel = this.player.groups().isEmpty()
                    ? Component.translatable("gui.org-player-controller.no_groups")
                    : Component.translatable("gui.org-player-controller.groups", String.join(", ", this.player.groups()));
            context.text(renderer, shorten(renderer, groupLabel.getString(), 168),
                    left + 2, top + 94 + HEADER_EXTRA_HEIGHT, 0xFFDDDDDD, true);
        }
    }
}
