package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.ControllerLogic;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.ixce.orgplayercontroller.PlayerListNetwork.ScheduleRow;
import com.ixce.orgplayercontroller.PlayerListNetwork;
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

final class ScheduleScreen extends ControllerScreen {
    private final Screen previous;
    private final String name;
    private PlayerRow player;
    private TextFieldWidget delay;
    private ControllerLogic.DelayUnit unit = ControllerLogic.DelayUnit.SECONDS;
    private ButtonWidget login;
    private ButtonWidget logout;
    private ButtonWidget relogin;
    private final List<ButtonWidget> cancelButtons = new ArrayList<>();
    private ButtonWidget previousPage;
    private ButtonWidget nextPage;
    private List<ScheduleRow> allSchedules = List.of();
    private List<ScheduleRow> schedules = List.of();
    private String query = "";
    private String scheduleStatus = "loading";
    private boolean canCancel;
    private int page;
    private final ClientRequests requests = new ClientRequests();
    private ButtonWidget cancelSelected;
    private int retryDelay = 20;
    private int scheduleRefreshTicks;

    ScheduleScreen(PlayerListScreen list, Screen previous, PlayerRow player) {
        super(list, player == null ? Text.translatable("gui.org-player-controller.schedule.global_title")
                : Text.translatable("gui.org-player-controller.schedule.title", player.name()));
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
            Text searchLabel = Text.translatable("gui.org-player-controller.schedule.search");
            TextFieldWidget search = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                    left + 2, top + 7, 256, BUTTON_HEIGHT, searchLabel));
            search.setMaxLength(64);
            search.setPlaceholder(searchLabel);
            search.setText(this.query);
            search.setChangedListener(value -> {
                if (!value.equals(this.query)) {
                    this.query = value;
                    this.page = 0;
                    this.filterSchedules();
                }
            });
        } else {
            Text delayLabel = ui("schedule.delay");
            String draft = this.delay == null ? "" : this.delay.getText();
            this.delay = this.addDrawableChild(new TextFieldWidget(this.textRenderer, left + 2, top + 8, 169, BUTTON_HEIGHT, delayLabel));
            this.delay.setMaxLength(9);
            this.delay.setTextPredicate(value -> value.matches("[0-9]*"));
            this.delay.setPlaceholder(delayLabel);
            this.delay.setText(draft);

            addDrawableChild(ButtonWidget.builder(unitLabel(), button -> {
                var units = ControllerLogic.DelayUnit.values();
                unit = units[(unit.ordinal() + 1) % units.length];
                button.setMessage(unitLabel());
                updateButtons();
            }).dimensions(left + 176, top + 8, 82, BUTTON_HEIGHT).build());
            this.login = this.addDrawableChild(ButtonWidget.builder(
                    Text.translatable("gui.org-player-controller.schedule.login"),
                    button -> this.submit("login")
            ).dimensions(left + 2, top + 28, 82, BUTTON_HEIGHT).build());
            this.logout = this.addDrawableChild(ButtonWidget.builder(
                    Text.translatable("gui.org-player-controller.schedule.logout"),
                    button -> this.submit("logout")
            ).dimensions(left + 89, top + 28, 82, BUTTON_HEIGHT).build());
            this.relogin = this.addDrawableChild(ButtonWidget.builder(
                    Text.translatable("gui.org-player-controller.schedule.type.relogin"),
                    button -> this.submit("relogin")
            ).dimensions(left + 176, top + 28, 82, BUTTON_HEIGHT).build());
            this.delay.setChangedListener(value -> this.updateButtons());
            this.updateButtons();

        }

        this.cancelButtons.clear();
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = row;
            ButtonWidget cancel = this.addDrawableChild(ButtonWidget.builder(
                    Text.translatable("gui.org-player-controller.schedule.cancel"),
                    button -> this.cancel(this.schedules.get(this.page * VISIBLE_ROWS + index).name())
            ).dimensions(left + 191, listTop + 16 + row * BUTTON_ROW_STEP, 67, BUTTON_HEIGHT).build());
            cancel.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.schedule.cancel_player")));
            this.cancelButtons.add(cancel);
        }
        this.previousPage = this.addDrawableChild(ButtonWidget.builder(Text.literal("<"), button -> {
            this.page--;
            this.updateScheduleButtons();
        }).dimensions(left + 2, listTop + 96, 18, BUTTON_HEIGHT).build());
        this.nextPage = this.addDrawableChild(ButtonWidget.builder(Text.literal(">"), button -> {
            this.page++;
            this.updateScheduleButtons();
        }).dimensions(left + 52, listTop + 96, 18, BUTTON_HEIGHT).build());
        if (this.name != null) {
            cancelSelected = this.addDrawableChild(ButtonWidget.builder(
                    Text.translatable("gui.org-player-controller.schedule.cancel_selected"), button -> this.cancel(this.schedules.getFirst().name()))
                    .dimensions(left + 75, listTop + 96, 96, BUTTON_HEIGHT).build());
            cancelSelected.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.schedule.cancel_player")));
        }
        this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                .dimensions(left + 176, listTop + 96, 82, BUTTON_HEIGHT).build());
        this.updateScheduleButtons();
        this.refreshSchedules();
    }

    private Text unitLabel() {
        return ui("schedule." + unit.name().toLowerCase(java.util.Locale.ROOT) + "_unit");
    }

    private int seconds() {
        return delay.getText().isEmpty() ? 0 : unit.seconds(Integer.parseInt(delay.getText()));
    }

    private void submit(String action) {
        int seconds = seconds();
        if (seconds == 0) return;
        String amount = action.equals("relogin") ? Integer.toString(seconds * 20) : seconds + " s";
        this.owner().sendCommand("playerManager schedule " + action + " " + quote(this.name)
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
            ButtonWidget button = this.cancelButtons.get(row);
            button.visible = this.page * VISIBLE_ROWS + row < this.schedules.size();
            button.active = button.visible && this.canCancel && (name == null || player != null && !player.occupied());
        }
    }

    void updateButtons() {
        boolean valid = seconds() > 0;
        boolean invalid = !valid && !delay.getText().isEmpty();
        delay.setEditableColor(invalid ? ERROR : 0xFFE0E0E0);
        delay.setTooltip(invalid ? Tooltip.of(ui("schedule.invalid")) : null);
        boolean onlineFake = this.player != null && this.player.online() && this.player.fake();
        this.login.active = owner().permitted(login, "playerManager", "schedule", "login") && valid && this.player != null && this.player.saved() && !this.player.online();
        this.logout.active = owner().permitted(logout, "playerManager", "schedule", "logout") && valid && onlineFake;
        boolean canRelogin = this.owner().canUseCommand("playerManager", "schedule", "relogin");
        this.relogin.active = valid && onlineFake && canRelogin;
        String hint = !canRelogin ? "relogin_denied" : !onlineFake ? "relogin_offline" : "relogin_rule";
        this.relogin.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.schedule." + hint)));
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
    public void close() {
        this.client.setScreen(this.previous);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int left = this.width / 2 - 130;
        int top = this.windowTop();
        int listTop = this.listTop();
        int bottom = listTop + 118;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        drawWindow(context, this.textRenderer, this.title, left - 4, top, left + 264, bottom);
        drawInset(context, left - 4, top, left + 264, listTop - FRAME_MARGIN);
        drawInset(context, left - 4, listTop, left + 264, bottom);
        if (this.name == null) {
            context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.schedule.player"),
                    left + 5, listTop + 6, 0xFFDDDDDD, false);
            context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.schedule.action"),
                    left + 78, listTop + 6, 0xFFDDDDDD, false);
            Text sort = Text.translatable("gui.org-player-controller.schedule.remaining_ascending");
            context.drawText(this.textRenderer, sort, left + 184 - this.textRenderer.getWidth(sort),
                    listTop + 6, 0xFFDDDDDD, false);
        } else {
            context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.schedule.list"),
                    left + 2, listTop + 6, 0xFFDDDDDD, false);
        }
        if (this.schedules.isEmpty()) {
            String status = "ok".equals(this.scheduleStatus)
                    ? (this.allSchedules.isEmpty() ? "empty" : "no_matches") : this.scheduleStatus;
            context.drawCenteredTextWithShadow(this.textRenderer,
                    Text.translatable("gui.org-player-controller.schedule." + status), this.width / 2,
                    listTop + 42, 0xFFDDDDDD);
        }
        int start = this.page * VISIBLE_ROWS;
        for (int index = start; index < Math.min(start + VISIBLE_ROWS, this.schedules.size()); index++) {
            ScheduleRow row = this.schedules.get(index);
            int y = listTop + 16 + (index - start) * BUTTON_ROW_STEP;
            context.fill(left + 2, y, left + 187, y + 16, 0xFF414141);
            context.drawText(this.textRenderer, shorten(textRenderer, row.name(), 70),
                    left + 5, y + 4, 0xFFFFFFFF, true);
            context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.schedule.type." + row.action()),
                    left + 78, y + 4, 0xFFDDDDDD, true);
            long seconds = Math.ceilDiv(Math.max(0, row.remainingTicks()), 20);
            String remaining = String.format(java.util.Locale.ROOT, "%d:%02d:%02d",
                    seconds / 3600, seconds / 60 % 60, seconds % 60);
            if (mouseX >= left + 2 && mouseX < left + 76 && mouseY >= y && mouseY < y + 16
                    && textRenderer.getWidth(row.name()) > 70) {
                context.drawTooltip(textRenderer, Text.literal(row.name()).append("  ").append(ui("schedule.remaining", seconds)), mouseX, mouseY);
            }
            context.drawText(this.textRenderer, remaining,
                    left + 184 - this.textRenderer.getWidth(remaining), y + 4, seconds <= 10 ? WARNING : 0xFFDDDDDD, true);
        }
        context.drawCenteredTextWithShadow(this.textRenderer, (this.page + 1) + "/" + this.pageCount(),
                left + 36, listTop + 100, 0xFFDDDDDD);
        super.render(context, mouseX, mouseY, delta);
        this.owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }
}
