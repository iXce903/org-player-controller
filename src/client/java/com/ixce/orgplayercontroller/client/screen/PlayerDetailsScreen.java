package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerLocation;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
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
        super(list, Text.literal(player.name()));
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
        this.buildControls(this::addDrawableChild, this.textRenderer,
                this.width / 2 - 130, this.height / 2 - 96);
    }

    void buildControls(Consumer<ClickableWidget> addWidget,
                               TextRenderer renderer, int left, int top) {
        top += HEADER_EXTRA_HEIGHT;
        if (this.playerMissing || player.occupied() || loading) {
            this.addBackButton(addWidget, left, top);
            return;
        }
        ButtonWidget session = ButtonWidget.builder(Text.translatable(this.player.online()
                ? "gui.org-player-controller.disconnect" : "gui.org-player-controller.spawn"), button ->
                owner().sendCommand(this.player.online() ? "player " + this.nameArgument + " kill"
                        : "playerManager spawn " + this.nameArgument)
        ).dimensions(left + 2, top + 40, 80, BUTTON_HEIGHT).build();
        addWidget.accept(session);
        session.active = player.online() ? player.fake() && owner().permitted(session, "player", "player", "kill")
                : owner().permitted(session, "playerManager", "spawn");
        ButtonWidget recordButton = ButtonWidget.builder(Text.translatable(this.player.saved()
                ? "gui.org-player-controller.remove" : "gui.org-player-controller.save"), button -> {
            if (this.player.saved()) {
                owner().confirmRemove(this, this.player);
            } else {
                owner().sendCommand("playerManager save " + this.nameArgument);
            }
        }).dimensions(left + 2, top + footerOffset(), 96, BUTTON_HEIGHT).build();
        if (player.saved()) recordButton.setMessage(ui("remove").copy().withColor(0xFF5555));
        recordButton.active = owner().permitted(recordButton, "playerManager", player.saved() ? "remove" : "save");
        addWidget.accept(recordButton);
        ButtonWidget schedule = ButtonWidget.builder(Text.translatable("gui.org-player-controller.schedule.open"),
                button -> {
                    var client = owner().game();
                    client.setScreen(new ScheduleScreen(owner(), client.currentScreen, this.player));
                }).dimensions(left + 178, top + 40, 80, BUTTON_HEIGHT).build();
        schedule.active = owner().permitted(schedule, "playerManager", "schedule", "list");
        addWidget.accept(schedule);
        ButtonWidget control = ButtonWidget.builder(Text.translatable("gui.org-player-controller.control.open"),
                button -> {
                    var client = owner().game();
                    client.setScreen(new PlayerControlScreen(owner(), client.currentScreen, this.player));
                }).dimensions(left + 90, top + 40, 80, BUTTON_HEIGHT).build();
        control.active = player.online() && player.fake() && owner().permitted(control, "player", "player");
        addWidget.accept(control);

        if (!this.player.saved()) {
            this.addBackButton(addWidget, left, top);
            return;
        }
        Text autoLoginLabel = Text.translatable(this.player.autoLogin()
                ? "gui.org-player-controller.autologin.on" : "gui.org-player-controller.autologin.off");
        ButtonWidget auto = ButtonWidget.builder(autoLoginLabel, button ->
                owner().sendCommand("playerManager autologin " + this.nameArgument
                        + " " + !this.player.autoLogin())
        ).dimensions(left + 2, top + 60, 80, BUTTON_HEIGHT).build();
        auto.active = owner().permitted(auto, "playerManager", "autologin");
        addWidget.accept(auto);

        ButtonWidget modify = ButtonWidget.builder(Text.translatable("gui.org-player-controller.modify"),
                button -> {
                    var client = owner().game();
                    client.setScreen(new ModifyScreen(owner(), client.currentScreen, this.player));
                }).dimensions(left + 90, top + 60, 80, BUTTON_HEIGHT).build();
        modify.active = owner().permitted(modify, "playerManager", "modify", "startup");
        addWidget.accept(modify);

        ButtonWidget updateRecord = ButtonWidget.builder(Text.translatable("gui.org-player-controller.resave"),
                button -> owner().sendCommand("playerManager modify resave " + this.nameArgument)
        ).dimensions(left + 178, top + 60, 80, BUTTON_HEIGHT).build();
        updateRecord.active = player.online() && player.fake() && owner().permitted(updateRecord, "playerManager", "modify", "resave");
        addWidget.accept(updateRecord);

        Text commentLabel = Text.translatable("gui.org-player-controller.comment");
        TextFieldWidget comment = new TextFieldWidget(renderer,
                left + 2, top + 110, 168, BUTTON_HEIGHT, commentLabel);
        addWidget.accept(comment);
        comment.setMaxLength(Math.max(PacketByteBuf.DEFAULT_MAX_STRING_LENGTH, this.player.comment().length()));
        comment.setPlaceholder(commentLabel.copy().withColor(0xAAAAAA));
        ButtonWidget saveComment = ButtonWidget.builder(Text.translatable("gui.org-player-controller.save_comment"),
                button -> owner().sendCommand(this.commentCommand(comment.getText())))
                .dimensions(left + 178, top + 110, 80, BUTTON_HEIGHT).build();
        addWidget.accept(saveComment);
        boolean canComment = owner().permitted(saveComment, "playerManager", "modify", "comment");
        comment.setEditable(canComment);
        comment.setChangedListener(value -> {
            draft = value.equals(player.comment()) ? null : value;
            saveComment.active = canComment && this.commentCommand(value).length() <= PacketByteBuf.DEFAULT_MAX_STRING_LENGTH;
            if (canComment) saveComment.setTooltip(saveComment.active ? null : Tooltip.of(Text.translatable("gui.org-player-controller.comment_too_long")));
        });
        comment.setText(draft == null ? player.comment() : draft);

        ButtonWidget changeGroup = ButtonWidget.builder(Text.translatable("gui.org-player-controller.group_picker"), button -> {
            var client = this.owner().game();
            client.setScreen(new GroupPickerScreen(owner(), client.currentScreen, this.player));
            this.owner().refreshPlayers();
        }).dimensions(left + 178, top + 90, 80, BUTTON_HEIGHT).build();
        changeGroup.active = this.owner().canUseCommand("opcGroup", "set") || this.owner().permitted(changeGroup, "opcGroup", "clear");
        addWidget.accept(changeGroup);

        this.addBackButton(addWidget, left, top);
    }

    private String commentCommand(String value) {
        return "playerManager modify comment " + this.nameArgument + (value.isEmpty() ? "" : " " + quote(value));
    }

    private int footerOffset() {
        if (owner().selectedDetails == this && owner().isSplit()) return 179;
        return player.saved() && !playerMissing && !player.occupied() && !loading ? 140 : 60;
    }

    private void addBackButton(Consumer<ClickableWidget> addWidget,
                               int left, int top) {
        addWidget.accept(ButtonWidget.builder(Text.translatable("gui.back"),
                button -> {
                    if (owner().selectedDetails == this && owner().isSplit()) {
                        owner().selectedDetails = null;
                        clearRememberedPlayer();
                        owner().rebuild();
                    } else close();
                }).dimensions(left + 178, top + footerOffset(), 80, BUTTON_HEIGHT).build());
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
        if (owner().selectedDetails == this && owner().game().currentScreen == owner()) {
            owner().rebuild();
        } else if (owner().game().currentScreen == this) {
            this.clearAndInit();
        }
    }

    @Override
    public void close() {
        this.client.setScreen(owner());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 130;
        int top = this.height / 2 - 96;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        this.drawDetails(context, this.textRenderer, left, top, false);
        super.render(context, mouseX, mouseY, delta);
        owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }

    private int panelHeight() {
        if (this.playerMissing || !this.player.saved() || loading || player.occupied()) {
            return HEADER_EXTRA_HEIGHT + 60 + BUTTON_HEIGHT + PANEL_PADDING;
        }
        return HEADER_EXTRA_HEIGHT + 140 + BUTTON_HEIGHT + PANEL_PADDING;
    }

    void drawDetails(DrawContext context, TextRenderer renderer,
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
            Text dimension = switch (location.dimension()) {
                case "minecraft:overworld" -> Text.translatable("gui.org-player-controller.dimension.overworld");
                case "minecraft:the_nether" -> Text.translatable("gui.org-player-controller.dimension.nether");
                case "minecraft:the_end" -> Text.translatable("gui.org-player-controller.dimension.end");
                default -> Text.translatableWithFallback("dimension." + location.dimension().replace(':', '.'),
                        location.dimension());
            };
            Text position = Text.translatable("gui.org-player-controller.coordinates",
                    dimension, location.x(), location.y(), location.z());
            String label = renderer.trimToWidth(position.getString(), 152);
            int labelWidth = renderer.getWidth(label);
            context.drawText(renderer, label, left + 257 - labelWidth, top + 8, 0xFFDDDDDD, true);
            titleWidth -= labelWidth + 6;
        }
        var health = this.player.health();
        Text healthLabel = !this.playerMissing && this.player.online() && health != null
                ? Text.translatable("gui.org-player-controller.health",
                        String.format(Locale.ROOT, "%.1f", health.current()),
                        String.format(Locale.ROOT, "%.1f", health.maximum()))
                : null;
        Text status = failure != null ? Text.translatable("screen.org-player-controller.list." + failure)
                : this.playerMissing ? Text.translatable("gui.org-player-controller.player_missing")
                : player.occupied() ? Text.translatable("gui.org-player-controller.occupied")
                : loading ? Text.translatable("screen.org-player-controller.list.loading")
                : filterLabel(this.player.online() ? Filter.ONLINE : Filter.OFFLINE);
        int statusWidth = renderer.getWidth(status) + 6;
        String name = shorten(renderer, this.title.getString(), Math.max(0, titleWidth - statusWidth));
        context.drawText(renderer, name, left + 34, top + 8, 0xFFFFFFFF, true);
        int statusOffset = renderer.getWidth(name) + 6;
        context.drawText(renderer, renderer.trimToWidth(status.getString(), Math.max(0, titleWidth - statusOffset)),
                left + 34 + statusOffset, top + 8,
                failure != null || playerMissing || player.occupied() ? WARNING : loading || !player.online() ? MUTED : ONLINE, true);

        int x = left + 34;
        int right = left + 257;
        if (healthLabel != null) {
            right -= renderer.getWidth(healthLabel);
            context.drawText(renderer, healthLabel, right, top + 21, 0xFFFFAAAA, false);
            right -= 6;
        }
        String comment = this.playerMissing ? "" : this.player.comment();
        if (!comment.isBlank()) {
            int available = Math.max(0, right - x);
            int ellipsisWidth = renderer.getWidth("…");
            if (renderer.getWidth(comment) > available) {
                comment = available < ellipsisWidth ? "" : renderer.trimToWidth(comment, available - ellipsisWidth) + "…";
            }
            context.drawText(renderer, comment, x, top + 21, 0xFFDDDDDD, false);
        }
        var control = this.player.control();
        boolean showControl = !this.playerMissing && this.player.online() && control != null;
        Text saved = ui(player.saved() ? "saved" : "unsaved");
        int savedX = left + 257 - renderer.getWidth(saved);
        if (!playerMissing && !loading && !player.occupied()) {
            context.drawText(renderer, saved, savedX, top + 32, player.saved() ? ACCENT : MUTED, false);
        }
        if (showControl) {
            List<String> labels = new ArrayList<>();
            if (control.attackInterval() > 0) {
                labels.add(Text.translatable(control.running("attack")
                        ? "gui.org-player-controller.control.attack"
                        : "gui.org-player-controller.control.attack_ticks", control.attackInterval()).getString());
            }
            if (control.useInterval() > 0) {
                labels.add(Text.translatable(control.running("use")
                        ? "gui.org-player-controller.control.use"
                        : "gui.org-player-controller.control.use_ticks", control.useInterval()).getString());
            }
            if (control.sneaking()) {
                labels.add(Text.translatable("gui.org-player-controller.control.sneak").getString());
            }
            if (control.forward() != 0) labels.add(ui(control.forward() > 0 ? "control.forward" : "control.backward").getString());
            if (control.strafe() != 0) labels.add(ui(control.strafe() > 0 ? "control.left" : "control.right").getString());
            String action = labels.isEmpty() ? Text.translatable("gui.org-player-controller.control.idle").getString()
                    : String.join(" · ", labels);
            context.drawText(renderer, shorten(renderer, action, savedX - x - 4),
                    x, top + 32, 0xFFDDDDDD, false);
        }
        if (this.player.saved() && !this.playerMissing && !player.occupied() && !loading) {
            context.fill(left + 2, top + 89, left + 258, top + 90, 0xFF696969);
            int divider = top + HEADER_EXTRA_HEIGHT + footerOffset() - 6;
            context.fill(left + 2, divider, left + 258, divider + 1, 0xFF696969);
            Text groupLabel = this.player.groups().isEmpty()
                    ? Text.translatable("gui.org-player-controller.no_groups")
                    : Text.translatable("gui.org-player-controller.groups", String.join(", ", this.player.groups()));
            context.drawText(renderer, shorten(renderer, groupLabel.getString(), 168),
                    left + 2, top + 94 + HEADER_EXTRA_HEIGHT, 0xFFDDDDDD, true);
        }
    }
}
