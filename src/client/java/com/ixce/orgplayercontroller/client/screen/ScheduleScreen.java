package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.ControllerLogic;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.ixce.orgplayercontroller.PlayerListNetwork.ScheduleRow;
import com.ixce.orgplayercontroller.PlayerListNetwork;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;
import static com.ixce.orgplayercontroller.client.screen.PlayerListScreen.*;

final class ScheduleScreen extends ControllerScreen {
    private final Screen previous;
    private final String name;
    private PlayerRow player;
    private ControllerEditBox delay;
    private ControllerLogic.DelayUnit unit = ControllerLogic.DelayUnit.SECONDS;
    private Button login;
    private Button logout;
    private Button relogin;
    private final List<Button> cancelButtons = new ArrayList<>();
    private Button previousPage;
    private Button nextPage;
    private List<ScheduleRow> allSchedules = List.of();
    private List<ScheduleRow> schedules = List.of();
    private String query = "";
    private String scheduleStatus = "loading";
    private boolean canCancel;
    private int page;
    private final ClientRequests requests = new ClientRequests();
    private Button cancelSelected;
    private int retryDelay = 20;
    private int scheduleRefreshTicks;

    ScheduleScreen(PlayerListScreen list, Screen previous, PlayerRow player) {
        super(list, player == null ? Component.translatable("gui.org-player-controller.schedule.global_title")
                : Component.translatable("gui.org-player-controller.schedule.title", player.name()));
        this.previous = previous;
        this.name = player == null ? null : player.name();
        this.player = player;
    }

    private int windowTop() {
        return this.height / 2 - (this.name == null ? 70 : 82);
    }

    private int listTop() {
        return this.windowTop() + (this.name == null ? 30 : 53);
    }

    @Override
    String targetName() {
        return name;
    }

    @Override
    protected void init() {
        int left = this.width / 2 - 130;
        int top = this.windowTop();
        int listTop = this.listTop();
        if (this.name == null) {
            Component searchLabel = Component.translatable("gui.org-player-controller.schedule.search");
            ControllerEditBox search = this.addRenderableWidget(new ControllerEditBox(this.font,
                    left + 2, top + 7, 256, BUTTON_HEIGHT, searchLabel));
            search.setMaxLength(64);
            search.setHint(searchLabel);
            search.setValue(this.query);
            search.setResponder(value -> {
                if (!value.equals(this.query)) {
                    this.query = value;
                    this.page = 0;
                    this.filterSchedules();
                }
            });
        } else {
            Component delayLabel = ui("schedule.delay");
            String draft = this.delay == null ? "" : this.delay.getValue();
            this.delay = this.addRenderableWidget(new ControllerEditBox(this.font, left + 2, top + 8, 169, BUTTON_HEIGHT, delayLabel));
            this.delay.setMaxLength(9);
            this.delay.setTextPredicate(value -> value.matches("[0-9]*"));
            this.delay.setHint(delayLabel);
            this.delay.setValue(draft);

            addRenderableWidget(Button.builder(unitLabel(), button -> {
                var units = ControllerLogic.DelayUnit.values();
                unit = units[(unit.ordinal() + 1) % units.length];
                button.setMessage(unitLabel());
                updateButtons();
            }).bounds(left + 176, top + 8, 82, BUTTON_HEIGHT).build());
            this.login = this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.org-player-controller.schedule.login"),
                    button -> this.submit("login")
            ).bounds(left + 2, top + 28, 82, BUTTON_HEIGHT).build());
            this.logout = this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.org-player-controller.schedule.logout"),
                    button -> this.submit("logout")
            ).bounds(left + 89, top + 28, 82, BUTTON_HEIGHT).build());
            this.relogin = this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.org-player-controller.schedule.type.relogin"),
                    button -> this.submit("relogin")
            ).bounds(left + 176, top + 28, 82, BUTTON_HEIGHT).build());
            this.delay.setResponder(value -> this.updateButtons());
            this.updateButtons();

        }

        this.cancelButtons.clear();
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = row;
            Button cancel = this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.org-player-controller.schedule.cancel"),
                    button -> this.cancel(this.schedules.get(this.page * VISIBLE_ROWS + index).name())
            ).bounds(left + 191, listTop + 16 + row * BUTTON_ROW_STEP, 67, BUTTON_HEIGHT).build());
            cancel.setTooltip(Tooltip.create(Component.translatable("gui.org-player-controller.schedule.cancel_player")));
            this.cancelButtons.add(cancel);
        }
        this.previousPage = this.addRenderableWidget(Button.builder(Component.literal("<"), button -> {
            this.page--;
            this.updateScheduleButtons();
        }).bounds(left + 2, listTop + 96, 18, BUTTON_HEIGHT).build());
        this.nextPage = this.addRenderableWidget(Button.builder(Component.literal(">"), button -> {
            this.page++;
            this.updateScheduleButtons();
        }).bounds(left + 52, listTop + 96, 18, BUTTON_HEIGHT).build());
        if (this.name != null) {
            cancelSelected = this.addRenderableWidget(Button.builder(
                    Component.translatable("gui.org-player-controller.schedule.cancel_selected"), button -> this.cancel(this.schedules.getFirst().name()))
                    .bounds(left + 75, listTop + 96, 96, BUTTON_HEIGHT).build());
            cancelSelected.setTooltip(Tooltip.create(Component.translatable("gui.org-player-controller.schedule.cancel_player")));
        }
        this.addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> this.onClose())
                .bounds(left + 176, listTop + 96, 82, BUTTON_HEIGHT).build());
        this.updateScheduleButtons();
        this.refreshSchedules();
    }

    private Component unitLabel() {
        return ui("schedule." + unit.name().toLowerCase(java.util.Locale.ROOT) + "_unit");
    }

    private int seconds() {
        return delay.getValue().isEmpty() ? 0 : unit.seconds(Integer.parseInt(delay.getValue()));
    }

    private void submit(String action) {
        int seconds = seconds();
        if (seconds == 0) return;
        String amount = action.equals("relogin") ? Integer.toString(seconds * 20) : seconds + " s";
        this.owner().sendCommand("playerManager schedule " + action + " " + com.mojang.brigadier.arguments.StringArgumentType.escapeIfRequired(this.name)
                + " " + amount);
        this.scheduleRefreshTicks = 0;
    }

    private void cancel(String playerName) {
        if (!canCancel || (name != null && !name.equalsIgnoreCase(playerName))) return;
        this.owner().sendCommand("playerManager schedule cancel " + quote(playerName));
        this.scheduleRefreshTicks = 0;
    }

    private void refreshSchedules() {
        if (!requests.send("schedule", name == null ? "" : name)) {
            scheduleStatus = "unsupported";
            return;
        }
        scheduleRefreshTicks = 20;
    }

    void updateSchedules(PlayerListNetwork.ScheduleResponse response) {
        if (!requests.accepts(response.sequence())) return;
        try {
            String json = requests.read(response.status(), response.json());
            if (json == null) return;
            allSchedules = List.copyOf(new PlayerListNetwork.ScheduleResponse(
                    response.sequence(), "ok", response.canCancel(), json).rows());
            scheduleStatus = "ok";
            canCancel = response.canCancel();
            retryDelay = 20;
            filterSchedules();
        } catch (RuntimeException e) {
            failed(response.status());
        }
    }

    private void failed(String status) {
        scheduleStatus = switch (status) {
            case "denied", "too_large" -> status;
            default -> "error";
        };
        canCancel = false;
        allSchedules = List.of();
        scheduleRefreshTicks = retryDelay = Math.min(400, retryDelay * 2);
        filterSchedules();
    }

    private void filterSchedules() {
        schedules = ControllerLogic.schedules(allSchedules, name, query);
        this.updateScheduleButtons();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (vertical == 0 || pageCount() <= 1) return super.mouseScrolled(x, y, horizontal, vertical);
        page = Math.clamp(page + (vertical > 0 ? -1 : 1), 0, pageCount() - 1);
        updateScheduleButtons();
        return true;
    }

    private int pageCount() {
        return Math.max(1, Math.ceilDiv(this.schedules.size(), VISIBLE_ROWS));
    }

    void updateScheduleButtons() {
        this.page = Math.min(this.page, this.pageCount() - 1);
        if (cancelSelected != null) cancelSelected.active = canCancel && !schedules.isEmpty()
                && player != null && !player.occupied();
        this.previousPage.active = this.page > 0;
        this.nextPage.active = this.page + 1 < this.pageCount();
        for (int row = 0; row < this.cancelButtons.size(); row++) {
            Button button = this.cancelButtons.get(row);
            ScreenCompat.setVisible(button, this.page * VISIBLE_ROWS + row < this.schedules.size());
            button.active = ScreenCompat.visible(button) && this.canCancel && (name == null || player != null && !player.occupied());
        }
    }

    void updateButtons() {
        boolean valid = seconds() > 0;
        boolean invalid = !valid && !delay.getValue().isEmpty();
        delay.setTextColor(invalid ? ERROR : 0xFFE0E0E0);
        delay.setTooltip(invalid ? Tooltip.create(ui("schedule.invalid")) : null);
        boolean onlineFake = this.player != null && this.player.online() && this.player.fake();
        this.login.active = owner().permitted(login, "playerManager", "schedule", "login") && valid && this.player != null && this.player.saved() && !this.player.online();
        this.logout.active = owner().permitted(logout, "playerManager", "schedule", "logout") && valid && onlineFake;
        boolean canRelogin = this.owner().canUseCommand("playerManager", "schedule", "relogin");
        this.relogin.active = valid && onlineFake && canRelogin;
        String hint = !canRelogin ? "relogin_denied" : !onlineFake ? "relogin_offline" : "relogin_rule";
        this.relogin.setTooltip(Tooltip.create(Component.translatable("gui.org-player-controller.schedule." + hint)));
    }

    void updatePlayer(List<PlayerRow> snapshot) {
        if (this.name != null) {
            this.player = snapshot.stream().filter(row -> row.name().equalsIgnoreCase(this.name)).findFirst().orElse(null);
            this.updateButtons();
            this.updateScheduleButtons();
        }
    }

    @Override
    public void tick() {
        this.owner().tick();
        if (requests.tickTimeout()) failed("error");
        if (this.scheduleRefreshTicks > 0) {
            this.scheduleRefreshTicks--;
        }
        if (!requests.busy() && this.scheduleRefreshTicks == 0
                && !"unsupported".equals(scheduleStatus) && !"denied".equals(scheduleStatus) && !"too_large".equals(scheduleStatus)) {
            this.refreshSchedules();
        }
    }

    @Override
    public void onClose() {
        owner().returnTo(this.previous);
    }

    @Override
    protected void drawPanel(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 130;
        int top = this.windowTop();
        int listTop = this.listTop();
        int bottom = listTop + 118;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.font, this.title, left - 4, top, left + 264, bottom);
        drawInset(context, left - 4, top, left + 264, listTop - FRAME_MARGIN);
        drawInset(context, left - 4, listTop, left + 264, bottom);
        if (this.name == null) {
            context.text(this.font, Component.translatable("gui.org-player-controller.schedule.player"),
                    left + 5, listTop + 6, 0xFFDDDDDD, false);
            context.text(this.font, Component.translatable("gui.org-player-controller.schedule.action"),
                    left + 78, listTop + 6, 0xFFDDDDDD, false);
            Component sort = Component.translatable("gui.org-player-controller.schedule.remaining_ascending");
            context.text(this.font, sort, left + 184 - this.font.width(sort),
                    listTop + 6, 0xFFDDDDDD, false);
        } else {
            context.text(this.font, Component.translatable("gui.org-player-controller.schedule.list"),
                    left + 2, listTop + 6, 0xFFDDDDDD, false);
        }
        if (this.schedules.isEmpty()) {
            String status = "ok".equals(this.scheduleStatus)
                    ? (this.allSchedules.isEmpty() ? "empty" : "no_matches") : this.scheduleStatus;
            context.centeredText(this.font,
                    Component.translatable("gui.org-player-controller.schedule." + status), this.width / 2,
                    listTop + 42, 0xFFDDDDDD);
        }
        int start = this.page * VISIBLE_ROWS;
        for (int index = start; index < Math.min(start + VISIBLE_ROWS, this.schedules.size()); index++) {
            ScheduleRow row = this.schedules.get(index);
            int y = listTop + 16 + (index - start) * BUTTON_ROW_STEP;
            context.fill(left + 2, y, left + 187, y + 16, 0xFF414141);
            context.text(this.font, shorten(font, row.name(), 70),
                    left + 5, y + 4, 0xFFFFFFFF, true);
            context.text(this.font, Component.translatable("gui.org-player-controller.schedule.type." + row.action()),
                    left + 78, y + 4, 0xFFDDDDDD, true);
            long seconds = Math.ceilDiv(Math.max(0, row.remainingTicks()), 20);
            String remaining = String.format(java.util.Locale.ROOT, "%d:%02d:%02d",
                    seconds / 3600, seconds / 60 % 60, seconds % 60);
            if (mouseX >= left + 2 && mouseX < left + 76 && mouseY >= y && mouseY < y + 16
                    && font.width(row.name()) > 70) {
                context.setTooltipForNextFrame(font, Component.literal(row.name()).append("  ").append(ui("schedule.remaining", seconds)), mouseX, mouseY);
            }
            context.text(this.font, remaining,
                    left + 184 - this.font.width(remaining), y + 4, seconds <= 10 ? WARNING : 0xFFDDDDDD, true);
        }
        context.centeredText(this.font, (this.page + 1) + "/" + this.pageCount(),
                left + 36, listTop + 100, 0xFFDDDDDD);
        super.drawPanel(context, mouseX, mouseY, delta);
        this.owner().drawOperationMessages(context, this.font, this.width, this.height - 3);
    }
}
