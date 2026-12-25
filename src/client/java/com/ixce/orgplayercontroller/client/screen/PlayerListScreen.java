package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.ControllerLogic;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.ixce.orgplayercontroller.PlayerListNetwork;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.CommandNode;
import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;

public final class PlayerListScreen extends PanelScreen {

    private static final int NARROW_ROW_TOP = 85;
    private static final int SPLIT_ROW_TOP = 66;
    static final int MAX_BATCH_SIZE = 256;
    // Org increments the suffix after processing the last number.
    static final int MAX_BATCH_NUMBER = Integer.MAX_VALUE - 1;
    private static final WidgetSprites SEARCH_TEXTURES = new WidgetSprites(
            Identifier.withDefaultNamespace("widget/text_field"), Identifier.withDefaultNamespace("widget/text_field_highlighted"));
    private final List<Button> detailsButtons = new ArrayList<>();
    enum Filter {
        ALL, ONLINE, OFFLINE, UNGROUPED
    }

    private ControllerLogic.Sort sort = ControllerLogic.Sort.DEFAULT;
    private Button backPage, nextPage;
    private Filter statusFilter = Filter.ALL;
    String selectedGroupFilter;
    String search = "";
    List<PlayerRow> allPlayers = List.of();
    private record GroupRow(String group, PlayerRow player, String count) {}

    private List<GroupRow> groupRows = List.of();
    final Set<String> expandedGroups = new HashSet<>();
    private List<PlayerRow> players = List.of();
    private Component message = Component.empty();
    int firstRow;
    int refreshTicks;
    private final List<ControllerLogic.Batch> batches = new ArrayList<>();
    private String rosterDigest = "";
    private Map<String, Integer> playerIndex = Map.of();
    private int detailsRefreshTicks;
    private long feedbackExpiresAt;
    private final Deque<Component> operationMessages = new ArrayDeque<>();

    private final ClientRequests roster = new ClientRequests();
    private final ClientRequests detail = new ClientRequests();
    private String requestedName;
    private int listAge = 200;
    private int retryDelay = 20;
    private int batchInterval = 20;
    private int feedbackTicks;
    private int batchCountdown;
    private boolean initialized;
    private String renameFrom;
    private String renameTo;

    private static PlayerListScreen ownerOf(Screen screen) {
        if (screen instanceof ControllerConfirmation confirmation) return confirmation.owner();
        if (screen instanceof PlayerListScreen list) return list;
        return screen instanceof ControllerScreen child ? child.owner() : null;
    }

    public static void receiveGameMessage(Screen screen, Component message) {
        var owner = ownerOf(screen);
        if (owner == null || !(message.getContents() instanceof TranslatableContents text)) return;
        String key = text.getKey();
        boolean local = key.startsWith("gui.org-player-controller.");
        if (!local && (owner.feedbackTicks == 0 || !(key.startsWith("carpet-org-addition.command.playerManager.")
                || key.startsWith("carpet.commands.player.") || key.startsWith("commands.player.")))) return;
        if (key.equals("gui.org-player-controller.group_done")) owner.refreshTicks = 1;
        if (key.equals("gui.org-player-controller.rename_success") && owner.renameFrom != null
                && text.getArgs().length > 0 && owner.renameTo.equals(text.getArgs()[0])) {
            owner.renamed(owner.renameFrom, owner.renameTo);
        }
        owner.feedback(message);
    }

    void feedback(Component message) {
        if (operationMessages.size() == 3) operationMessages.removeFirst();
        Component copy = message.copy();
        if (message.getContents() instanceof TranslatableContents text && message.getStyle().getColor() == null) {
            String key = text.getKey();
            boolean partial = key.endsWith("group_done") && text.getArgs().length > 2
                    && text.getArgs()[2] instanceof Number skipped && skipped.intValue() > 0;
            int color = key.matches(".*(fail|failed|denied|invalid|missing|aborted|error|blank|already_joined|busy|condition|rule.disable)$") ? ERROR
                    : partial || key.endsWith("timeout") || key.endsWith("no_targets") ? WARNING
                    : key.endsWith("success") || key.endsWith("group_done")
                    || key.matches("carpet-org-addition[.]command[.]playerManager[.]schedule[.](login|logout|relogin)([.](modify|cancel|set_interval))?")
                    ? ONLINE : ACCENT;
            copy = message.copy().withColor(color & 0xFFFFFF);
        }
        operationMessages.addLast(copy);
        feedbackExpiresAt = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
    }

    void requestRename(String from, String to) {
        renameFrom = from;
        renameTo = to;
        sendCommand("opcRenameGroup " + quote(from) + " " + quote(to));
    }

    void renamed(String from, String to) {
        if (from.equals(selectedGroupFilter)) {
            selectedGroupFilter = ControllerLogic.renamed(selectedGroupFilter, from, to);
            search = to;
        }
        if (expandedGroups.remove(from)) expandedGroups.add(to);
        renameFrom = renameTo = null;
    }

    void drawOperationMessages(GuiGraphicsExtractor context, Font renderer, int width, int bottom) {
        long remaining = feedbackExpiresAt - System.nanoTime();
        if (remaining <= 0) {
            this.operationMessages.clear();
        }
        if (this.operationMessages.isEmpty()) {
            return;
        }
        List<net.minecraft.util.FormattedCharSequence> lines = new ArrayList<>();
        int panelWidth = Math.min(340, width - 12);
        for (Component message : this.operationMessages) {
            lines.addAll(renderer.split(message, panelWidth - 12));
        }
        int lineHeight = renderer.lineHeight + 2;
        int controlsBottom = 0;
        if (ScreenCompat.current(minecraft) != null) {
            for (var child : ScreenCompat.current(minecraft).children()) {
                if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget && ScreenCompat.visible(widget)) {
                    controlsBottom = Math.max(controlsBottom, widget.getY() + widget.getHeight());
                }
            }
        }
        int available = bottom - controlsBottom;
        int padding = available < lineHeight + 8 ? 2 : 4;
        int visible = Math.clamp((available - 2 * padding) / lineHeight, 1, 3);
        int y = bottom - Math.min(lines.size(), visible) * lineHeight - 2 * padding;
        int x = (width - panelWidth) / 2;
        int alpha = (int) Math.min(255, remaining * 255 / 600_000_000L);
        if (alpha < 5) return;
        context.fill(x, y, x + panelWidth, bottom, ((alpha * 238 / 255) << 24) | 0x18181B);
        y += padding;
        for (int index = Math.max(0, lines.size() - visible); index < lines.size(); index++) {
            context.text(renderer, lines.get(index), x + 6, y, (alpha << 24) | 0xFFFFFF, true);
            y += lineHeight;
        }
    }
    private static String lastPlayerName;
    private String playerToRestore = lastPlayerName;
    private String targetPlayerName;
    PlayerDetailsScreen selectedDetails;

    public static void clearRememberedPlayer() {
        lastPlayerName = null;
    }

    boolean isSplit() {
        return this.width >= 424;
    }

    private int listCenter() {
        return this.isSplit() ? this.width / 2 - 136 : this.width / 2;
    }

    private int listPanelLeft() {
        return this.listCenter() - (this.isSplit() ? 67 : 133);
    }

    private int listPanelRight() {
        return this.isSplit() ? this.width / 2 - 64 - FRAME_MARGIN : this.width / 2 + 133;
    }

    private void selectPlayer(PlayerRow player) {
        lastPlayerName = player.name();
        if (this.isSplit() && this.selectedDetails != null
                && player.name().equalsIgnoreCase(this.selectedDetails.player.name())) {
            return;
        }
        PlayerDetailsScreen details = new PlayerDetailsScreen(this, player);
        if (this.isSplit()) {
            this.selectedDetails = details;
            this.rebuildWidgets();
        } else {
            ScreenCompat.open(this.minecraft, details);
        }
        this.fetchDetail(player.name());
    }

    public PlayerListScreen() {
        super(Component.translatable("screen.org-player-controller.title"));
    }

    public PlayerListScreen(String targetPlayerName) {
        this();
        this.targetPlayerName = targetPlayerName;
        this.playerToRestore = null;
    }

    @Override
    protected void init() {
        int centerX = this.listCenter();
        boolean split = this.isSplit();
        int top = this.height / 2 - 100;
        int controlLeft = this.listPanelLeft() + PANEL_PADDING;
        int controlRight = this.listPanelRight() - PANEL_PADDING;
        int controlWidth = controlRight - controlLeft;
        int searchTop = top + (split ? PANEL_PADDING : 17);
        int filterTop = searchTop + BUTTON_ROW_STEP;
        Component searchLabel = Component.translatable("gui.org-player-controller.search");
        EditBox searchField = this.addRenderableWidget(new EditBox(this.font,
                controlLeft, searchTop, controlWidth - BUTTON_HEIGHT - 2, BUTTON_HEIGHT, searchLabel));
        searchField.setMaxLength(64);
        searchField.setHint(searchLabel);
        searchField.setValue(this.search);
        Button clearSearch = this.addRenderableWidget(new Button(
                controlRight - BUTTON_HEIGHT, searchTop, BUTTON_HEIGHT, BUTTON_HEIGHT, Component.literal("×"), button -> searchField.setValue(""),
                narration -> Component.translatable("gui.org-player-controller.search_clear")) {
            @Override
            //? if <26.4 {
            protected void extractContents(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            //?} else {
            /*protected void extractContents(GuiGraphicsExtractor context) {
            *///?}
                boolean highlighted = this.active && this.isHovered();
                //? if <26.4 {
                var pipeline = net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED;
                //?} else {
                /*var pipeline = net.minecraft.client.gui.GuiPipeline.TEXTURED;
                *///?}
                context.blitSprite(pipeline, SEARCH_TEXTURES.get(true, highlighted),
                        this.getX(), this.getY(), this.getWidth(), this.getHeight());
                context.centeredText(font, getMessage(), getX() + getWidth() / 2, getY() + 4, active ? 0xFFFFFFFF : 0xFFA0A0A0);
            }
        });
        clearSearch.setTooltip(Tooltip.create(Component.translatable("gui.org-player-controller.search_clear")));
        clearSearch.active = !this.search.isEmpty();
        searchField.setResponder(query -> {
            clearSearch.active = !query.isEmpty();
            this.search = query;
            this.selectedGroupFilter = null;
            this.filterPlayers();
        });

        List<Button> statusButtons = new ArrayList<>();
        int buttonGap = split ? 3 : 2;
        int buttonSpace = controlWidth - 3 * buttonGap;
        int buttonWidth = buttonSpace / 4;
        int extraPixels = buttonSpace % 4;
        int filterX = controlLeft;
        for (Filter filter : List.of(Filter.ALL, Filter.ONLINE, Filter.OFFLINE)) {
            int width = buttonWidth + (statusButtons.size() < extraPixels ? 1 : 0);
            Button button = this.addRenderableWidget(Button.builder(filterLabel(filter), selected -> {
                this.statusFilter = filter;
                for (int i = 0; i < statusButtons.size(); i++) {
                    statusButtons.get(i).setMessage(statusLabel(Filter.values()[i]));
                }
                this.filterPlayers();
            }).bounds(filterX, filterTop, width, BUTTON_HEIGHT).build());
            button.setMessage(statusLabel(filter));
            button.setTooltip(Tooltip.create(filterLabel(filter)));
            statusButtons.add(button);
            filterX += width + buttonGap;
        }
        this.addRenderableWidget(Button.builder(Component.translatable("gui.org-player-controller.group_browser"),
                button -> ScreenCompat.open(this.minecraft, new GroupBrowserScreen(this))
        ).bounds(filterX, filterTop, buttonWidth, BUTTON_HEIGHT).build());

        int pagerY = filterTop + BUTTON_ROW_STEP;
        this.addRenderableWidget(Button.builder(sortLabel(), button -> {
            var modes = ControllerLogic.Sort.values();
            sort = modes[(sort.ordinal() + 1) % modes.length];
            button.setMessage(sortLabel());
            filterPlayers();
        }).bounds(controlLeft, pagerY, controlWidth - 68, BUTTON_HEIGHT).build());
        backPage = addRenderableWidget(Button.builder(Component.literal("<"), b -> movePage(-1))
                .bounds(controlRight - 65, pagerY, 15, BUTTON_HEIGHT).build());
        nextPage = addRenderableWidget(Button.builder(Component.literal(">"), b -> movePage(1))
                .bounds(controlRight - 15, pagerY, 15, BUTTON_HEIGHT).build());
        this.detailsButtons.clear();
        for (int row = 0; row < this.rowsPerPage(); row++) {
            int visibleRow = row;
            Button button = split ? new GroupListButton(controlLeft, top + SPLIT_ROW_TOP + row * BUTTON_ROW_STEP, controlWidth, visibleRow)
                    : Button.builder(Component.translatable("gui.org-player-controller.manage"),
                            widget -> this.selectRow(this.firstRow + visibleRow))
                            .bounds(controlRight - 43, top + NARROW_ROW_TOP + row * BUTTON_ROW_STEP, 43, BUTTON_HEIGHT).build();
            this.detailsButtons.add(this.addRenderableWidget(button));
        }
        int actionTop = this.listActionTop(top);
        int actionWidth = (controlWidth - 2) / 2;
        Button batch = this.addRenderableWidget(Button.builder(Component.translatable("gui.org-player-controller.batch.short"),
                button -> ScreenCompat.open(this.minecraft, new BatchPlayerScreen(this)))
                .bounds(controlLeft, actionTop, actionWidth, BUTTON_HEIGHT).build());
        batch.active = this.canUseBatchCommand("spawn") || this.canUseBatchCommand("drop");
        batch.setTooltip(Tooltip.create(Component.translatable(batch.active
                ? "gui.org-player-controller.batch.open" : "gui.org-player-controller.batch.unavailable")));
        Button schedules = this.addRenderableWidget(Button.builder(Component.translatable("gui.org-player-controller.schedule.global_open"),
                button -> ScreenCompat.open(this.minecraft, new ScheduleScreen(this, this, null)))
                .bounds(controlRight - actionWidth, actionTop, actionWidth, BUTTON_HEIGHT).build());
        schedules.active = canUseCommand("playerManager", "schedule", "list");
        schedules.setTooltip(Tooltip.create(Component.translatable("gui.org-player-controller.schedule.global_title")));

        if (split && this.selectedDetails != null) {
            this.selectedDetails.buildControls(this::addRenderableWidget, this.font,
                    this.width / 2 - 60, top);
        }
        this.filterPlayers(false);
        if (!initialized) {
            initialized = true;
            this.refreshPlayers();
        }
    }

    void refreshPlayers() {
        if (roster.busy()) {
            refreshTicks = 2;
            return;
        }
        listAge = 0;
        if (!roster.send("list", rosterDigest)) {
            setListError("unsupported");
        } else if (allPlayers.isEmpty()) {
            message = Component.translatable("screen.org-player-controller.list.loading");
        }
    }

    private void fetchDetail(String name) {
        if (name == null) return;
        requestedName = name;
        detailsRefreshTicks = 20;
        detail.send("detail", name);
    }

    private String activeName(Screen screen) {
        if (screen == this && isSplit() && selectedDetails != null) return selectedDetails.targetName();
        return screen instanceof ControllerScreen child ? child.targetName() : null;
    }

    private void setListError(String status) {
        replaceRoster(List.of());
        this.message = Component.translatable("screen.org-player-controller.list." + status);
        this.filterPlayers(false);
    }

    public static void receivePlayers(Screen screen, PlayerListNetwork.Response response) {
        PlayerListScreen list = ownerOf(screen);
        if (list == null) return;
        if (screen instanceof ControllerConfirmation confirmation) screen = confirmation.origin;
        boolean single = list.detail.accepts(response.sequence());
        ClientRequests request = single ? list.detail : list.roster;
        if (!request.accepts(response.sequence())) return;
        List<PlayerRow> snapshot;
        String digest = "";
        try {
            if (!single && response.status().equals("unchanged")) {
                request.read("ok", "");
                if (list.rosterDigest.isEmpty() || !list.rosterDigest.equals(response.json())) {
                    list.refreshTicks = 1;
                    return;
                }
                snapshot = list.allPlayers;
                digest = list.rosterDigest;
            } else {
                String json = request.read(response.status(), response.json());
                if (json == null) return;
                snapshot = List.copyOf(PlayerListNetwork.Response.decodeRows(json));
                if (!single) digest = com.ixce.orgplayercontroller.JsonParts.fingerprint(json);
            }
        } catch (RuntimeException e) {
            String status = switch (response.status()) {
                case "denied", "too_large" -> response.status();
                default -> "error";
            };
            if (!single || status.equals("denied")) list.setListError(status);
            if (single && !list.requestedName.equalsIgnoreCase(list.activeName(screen)) && !status.equals("denied")) return;
            list.requestFailed(screen, status);
            list.detailsRefreshTicks = list.retryDelay = Math.min(400, list.retryDelay * 2);
            return;
        }
        if (single) {
            if (!list.requestedName.equalsIgnoreCase(list.activeName(screen))) return;
            list.retryDelay = 20;
            list.mergeDetail(screen, snapshot);
            return;
        }
        boolean changed = !list.allPlayers.equals(snapshot);
        if (changed) list.replaceRoster(snapshot);
        list.rosterDigest = digest;
        list.batches.removeIf(batch -> {
            if (batch.observe(list::onlineFake)) {
                list.batchInterval = list.batchCountdown = 20;
                list.feedback(Component.translatable("gui.org-player-controller.batch.progress",
                        batch.label, batch.total - batch.remaining(), batch.total));
            }
            return batch.remaining() == 0;
        });
        list.message = Component.translatable("screen.org-player-controller.list.empty");
        if (changed) list.filterPlayers(false);
        if (screen == list && list.targetPlayerName != null) {
            String name = list.targetPlayerName;
            list.targetPlayerName = null;
            PlayerRow target = snapshot.stream()
                    .filter(player -> player.online() && player.fake() && player.name().equalsIgnoreCase(name))
                    .findFirst().orElse(null);
            if (target == null) {
                ScreenCompat.open(list.minecraft, null);
                return;
            }
            list.selectPlayer(target);
        } else if (screen == list && list.playerToRestore != null) {
            String name = list.playerToRestore;
            list.playerToRestore = null;
            snapshot.stream().filter(player -> player.name().equalsIgnoreCase(name)).findFirst()
                    .ifPresent(list::selectPlayer);
        }
        if (screen instanceof GroupBrowserScreen groups && (changed || groups.waiting()) || screen instanceof GroupPickerScreen) {
            list.updateChild(screen, snapshot);
        }
    }

    private void replaceRoster(List<PlayerRow> snapshot) {
        rosterDigest = "";
        allPlayers = snapshot;
        playerIndex = ControllerLogic.index(snapshot);
    }

    boolean onlineFake(String name) {
        Integer index = playerIndex.get(name.toLowerCase(Locale.ROOT));
        return index != null && allPlayers.get(index).online() && allPlayers.get(index).fake();
    }

    void trackBatch(ControllerLogic.Batch batch) {
        batches.add(batch);
        batchInterval = batchCountdown = 20;
        expandedGroups.add("");
    }

    void returnTo(Screen previous) {
        PlayerDetailsScreen details = previous == this ? selectedDetails
                : previous instanceof PlayerDetailsScreen page ? page : null;
        if (details != null) details.awaitRefresh();
        ScreenCompat.open(this.minecraft, previous);
        if (details != null) fetchDetail(details.targetName());
    }

    private void requestFailed(Screen screen, String status) {
        if (screen == this && isSplit() && selectedDetails != null) selectedDetails.failed(status);
        else if (screen instanceof PlayerDetailsScreen details) details.failed(status);
        else {
            updateChild(screen, List.of());
            feedback(Component.translatable("screen.org-player-controller.list." + status));
        }
    }

    private void mergeDetail(Screen screen, List<PlayerRow> rows) {
        PlayerRow current = rows.stream().filter(row -> row.name().equalsIgnoreCase(requestedName))
                .findFirst().orElse(null);
        int index = playerIndex.getOrDefault(requestedName.toLowerCase(Locale.ROOT), -1);
        PlayerRow old = index < 0 ? null : allPlayers.get(index);
        if (old == null ? current != null : current == null || old.online() != current.online()
                || old.fake() != current.fake() || old.saved() != current.saved() || old.autoLogin() != current.autoLogin()
                || !old.comment().equals(current.comment()) || !old.groups().equals(current.groups())) {
            List<PlayerRow> merged = new ArrayList<>(allPlayers);
            if (current == null) merged.remove(index);
            else if (index < 0) merged.add(current);
            else merged.set(index, current);
            replaceRoster(List.copyOf(merged));
            filterPlayers(false);
        }
        updateChild(screen, current == null ? List.of() : List.of(current));
    }

    public static void receiveSchedules(Screen screen, PlayerListNetwork.ScheduleResponse response) {
        if (screen instanceof ScheduleScreen schedule) schedule.updateSchedules(response);
    }

    private void updateChild(Screen screen, List<PlayerRow> snapshot) {
        if (screen == this && this.isSplit() && this.selectedDetails != null) {
            this.selectedDetails.updatePlayer(snapshot);
        } else if (screen instanceof GroupBrowserScreen groups) {
            groups.updateMembers();
        } else if (screen instanceof GroupPickerScreen picker) {
            picker.updateGroups(snapshot);
        } else if (screen instanceof ModifyScreen modify) {
            modify.updatePlayer(snapshot);
        } else if (screen instanceof PlayerControlScreen control) {
            control.updatePlayer(snapshot);
        } else if (screen instanceof ScheduleScreen schedule) {
            schedule.updatePlayer(snapshot);
        } else if (screen instanceof PlayerDetailsScreen details) {
            details.updatePlayer(snapshot);
        }
    }

    static Component filterLabel(Filter filter) {
        return Component.translatable("gui.org-player-controller.filter." + filter.name().toLowerCase(Locale.ROOT));
    }

    private Component sortLabel() {
        return ui("sort." + sort.name().toLowerCase(Locale.ROOT));
    }

    private Component statusLabel(Filter filter) {
        return filterLabel(filter).copy().withColor(filter == statusFilter ? 0x55FFFF : 0xFFFFFF);
    }

    private void movePage(int delta) {
        firstRow = Math.clamp(firstRow + delta * rowsPerPage(), 0, maxFirstRow());
        updateRowButtons();
    }

    private void filterPlayers() {
        this.filterPlayers(true);
    }

    private void filterPlayers(boolean resetScroll) {
        Boolean online = statusFilter == Filter.ALL ? null : statusFilter == Filter.ONLINE;
        players = sort.apply(ControllerLogic.players(allPlayers, online, selectedGroupFilter, search, groupLabel("")));
        if (isSplit()) this.rebuildGroupRows();
        this.firstRow = resetScroll ? 0 : Math.min(this.firstRow / rowsPerPage() * rowsPerPage(), this.maxFirstRow());
        this.updateRowButtons();
    }

    private int rowsPerPage() {
        return this.isSplit() ? 6 : 5;
    }

    private int listActionTop(int top) {
        return top + (this.isSplit() ? SPLIT_ROW_TOP : NARROW_ROW_TOP) + this.rowsPerPage() * BUTTON_ROW_STEP;
    }

    private String groupLabel(String name) {
        return name.isEmpty() ? filterLabel(Filter.UNGROUPED).getString() : name;
    }

    private final class GroupListButton extends Button {
        private final int row;

        @Override
        //? if <26.4 {
        public boolean isHoveredOrFocused() {
        //?} else {
        /*public boolean isHighlighted() {
        *///?}
            int index = PlayerListScreen.this.firstRow + this.row;
            if (index < PlayerListScreen.this.groupRows.size() && PlayerListScreen.this.groupRows.get(index).player() == null) {
                return this.isHovered() || (this.isFocused() && minecraft.getLastInputType().isKeyboard());
            }
            //? if <26.4 {
            return super.isHoveredOrFocused();
            //?} else {
            /*return super.isHighlighted();
            *///?}
        }

        private GroupListButton(int x, int y, int width, int row) {
            super(x, y, width, BUTTON_HEIGHT, Component.empty(),
                    button -> PlayerListScreen.this.selectRow(PlayerListScreen.this.firstRow + row),
                    DEFAULT_NARRATION);
            this.row = row;
        }

        @Override
        //? if <26.4 {
        protected void extractContents(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        //?} else {
        /*protected void extractContents(GuiGraphicsExtractor context) {
        *///?}
            GroupRow entry = PlayerListScreen.this.groupRows.get(PlayerListScreen.this.firstRow + this.row);
            if (entry.player() == null) {
                extractDefaultSprite(context);
                drawMessage(context, font, 0xFFFFFFFF);
                return;
            }
            boolean selected = selectedDetails != null && selectedDetails.player.name().equalsIgnoreCase(entry.player().name());
            int background = this.isHovered() ? 0xFF4D4C60 : selected ? 0xFF225563 : 0xFF303036;
            context.fill(this.getX(), this.getY(), this.getX() + this.getWidth(), this.getY() + this.getHeight(), background);
            if (selected) context.fill(getX(), getY(), getX() + 2, getY() + getHeight(), ACCENT);
            if (this.isHovered() || (this.isFocused() && minecraft.getLastInputType().isKeyboard())) {
                context.outline(this.getX(), this.getY(), this.getWidth(), this.getHeight(), 0xFFFFFFFF);
            } else {
                int bottom = this.getY() + this.getHeight();
                context.fill(this.getX(), bottom - 1, this.getX() + this.getWidth(), bottom, 0xFF888891);
            }
            this.drawMessage(context, PlayerListScreen.this.font, 0xFFF3F3F3);
        }

        public void drawMessage(GuiGraphicsExtractor context, Font renderer, int color) {
            GroupRow entry = PlayerListScreen.this.groupRows.get(PlayerListScreen.this.firstRow + this.row);
            int left = this.getX();
            int y = this.getY() + (this.getHeight() - renderer.lineHeight) / 2;
            PlayerRow player = entry.player();
            if (player == null) {
                String arrow = PlayerListScreen.this.expandedGroups.contains(entry.group()) ? "▼" : "▶";
                int countX = left + getWidth() - 18 - renderer.width(entry.count());
                context.text(renderer, shorten(renderer, groupLabel(entry.group()), countX - left - 8),
                        left + 5, y, color);
                context.text(renderer, entry.count(), countX, y, 0xFFDDDDDD);
                context.text(renderer, arrow, left + this.getWidth() - 5 - renderer.width(arrow), y, color);
                return;
            }

            String status = filterLabel(player.online() ? Filter.ONLINE : Filter.OFFLINE).getString();
            int statusWidth = renderer.width(status);
            int nameWidth = this.getWidth() - 19 - statusWidth;
            String name = shorten(renderer, player.name(), player.comment().isEmpty() ? nameWidth : Math.min(52, nameWidth));
            int statusX = left + 9 + renderer.width(name) + 5;
            context.text(renderer, name, left + 9, y, color);
            context.text(renderer, status, statusX, y, player.online() ? ONLINE : MUTED);
            int commentX = statusX + statusWidth + 5;
            String comment = renderer.plainSubstrByWidth(player.comment(), left + this.getWidth() - 5 - commentX);
            context.text(renderer, comment, commentX, y, color);
        }
    }

    private int rowCount() {
        return this.isSplit() ? this.groupRows.size() : this.players.size();
    }

    private void rebuildGroupRows() {
        Map<String, List<PlayerRow>> groups = new TreeMap<>();
        for (PlayerRow player : this.players) {
            List<String> names = player.groups().isEmpty() ? List.of("") : player.groups();
            for (String name : names) {
                groups.computeIfAbsent(name, key -> new ArrayList<>()).add(player);
            }
        }
        List<GroupRow> rows = new ArrayList<>();
        groups.forEach((name, members) -> {
            long online = members.stream().filter(PlayerRow::online).count();
            rows.add(new GroupRow(name, null, online + "/" + members.size()));
            if (this.expandedGroups.contains(name)) {
                for (PlayerRow player : members) {
                    rows.add(new GroupRow(name, player, ""));
                }
            }
        });
        this.groupRows = rows;
    }

    private void selectRow(int index) {
        if (!this.isSplit()) {
            this.selectPlayer(this.players.get(index));
            return;
        }
        GroupRow row = this.groupRows.get(index);
        if (row.player() != null) {
            this.selectPlayer(row.player());
        } else {
            if (!this.expandedGroups.remove(row.group())) {
                this.expandedGroups.add(row.group());
            }
            this.filterPlayers(false);
        }
    }

    private void updateRowButtons() {
        backPage.active = firstRow > 0;
        nextPage.active = firstRow < maxFirstRow();
        for (int row = 0; row < this.detailsButtons.size(); row++) {
            int index = this.firstRow + row;
            Button details = this.detailsButtons.get(row);
            ScreenCompat.setVisible(details, index < this.rowCount());
            if (ScreenCompat.visible(details)) {
                if (this.isSplit()) {
                    GroupRow entry = this.groupRows.get(index);
                    PlayerRow player = entry.player();
                    Component label = player == null ? Component.literal(this.groupLabel(entry.group()))
                            : Component.literal(player.name() + " ").append(filterLabel(player.online() ? Filter.ONLINE : Filter.OFFLINE))
                                    .append(" ").append(player.comment());
                    details.setMessage(label);
                    details.setTooltip(Tooltip.create(label));
                    details.active = true;
                } else {
                    details.setMessage(Component.translatable("gui.org-player-controller.manage"));
                    String name = players.get(index).name();
                    details.setTooltip(font.width(name) > 94 ? Tooltip.create(Component.literal(name)) : null);
                    details.active = true;
                }
            }
        }
    }

    void confirmRemove(PlayerDetailsScreen details, PlayerRow player) {
        this.showConfirmation(confirmed -> {
            returnTo(this.selectedDetails == details ? this : details);
            if (confirmed) {
                this.sendCommand("playerManager remove " + StringArgumentType.escapeIfRequired(player.name()));
            }
        }, Component.translatable("gui.org-player-controller.remove"),
                Component.translatable("gui.org-player-controller.remove.confirm", player.name()));
    }

    void showConfirmation(BooleanConsumer action, Component title, Component message) {
        ScreenCompat.open(this.minecraft, new ControllerConfirmation(action, title, message));
    }

    private final class ControllerConfirmation extends ConfirmScreen {
        private final Screen origin;

        ControllerConfirmation(BooleanConsumer action, Component title, Component message) {
            super(action, title, message);
            origin = ScreenCompat.current(PlayerListScreen.this.minecraft);
        }

        PlayerListScreen owner() { return PlayerListScreen.this; }

        @Override
        protected void addButtons(LinearLayout buttons) {
            super.addButtons(buttons);
            buttons.visitWidgets(button -> button.setHeight(BUTTON_HEIGHT));
        }
        @Override
        //? if <26.4 {
        public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
            super.extractBackground(context, mouseX, mouseY, delta);
        //?} else {
        /*public void extractBackground(GuiGraphicsExtractor context) {
            super.extractBackground(context);
        *///?}
            int left = this.layout.getX() - PANEL_PADDING;
            int top = this.layout.getY() - PANEL_PADDING;
            int right = this.layout.getX() + this.layout.getWidth() + PANEL_PADDING;
            int bottom = this.layout.getY() + this.layout.getHeight() + PANEL_PADDING;
            drawFrame(context, left, top - FRAME_MARGIN, right, bottom);
            drawInset(context, left, top, right, bottom);
        }

    }

    void sendCommand(String command) {
        var connection = this.minecraft.getConnection();
        if (connection != null) {
            if (feedbackTicks == 0) {
                this.operationMessages.clear();
            }
            this.feedbackTicks = 80;
            if (command.startsWith("opcToggle ") || command.startsWith("opcAction ")) {
                detailsRefreshTicks = 1;
            } else if (!command.startsWith("playerManager schedule ") && !command.startsWith("player ")) {
                this.refreshTicks = 5;
            } else {
                detailsRefreshTicks = 4;
            }
            connection.sendCommand(command);
        }
    }

    boolean permitted(Button button, String... path) {
        boolean allowed = canUseCommand(path);
        if (!allowed) button.setTooltip(Tooltip.create(Component.translatable("gui.org-player-controller.no_permission")));
        return allowed;
    }

    boolean canUseCommand(String... path) {
        var connection = this.minecraft.getConnection();
        if (connection == null) {
            return false;
        }
        //? if <26.4 {
        CommandNode<?> node = connection.getCommands().getRoot();
        //?} else {
        /*CommandNode<?> node = ((carpet.mixins.CommandBoxAccessor<?>) connection.commandSuggestions()).carpet$getDispatcher().getRoot();
        *///?}
        for (String segment : path) {
            node = node.getChild(segment);
            if (node == null) {
                return false;
            }
        }
        return true;
    }

    boolean canUseBatchCommand(String action) {
        return this.canUseCommand("playerManager", "batch", "prefix", "start", "end", action);
    }

    @Override
    public void tick() {
        Screen screen = ScreenCompat.current(minecraft);
        String name = activeName(screen);
        if (roster.tickTimeout()) {
            setListError("error");
            requestFailed(screen, "error");
        }
        if (detail.tickTimeout()) {
            if (requestedName.equalsIgnoreCase(name)) requestFailed(screen, "error");
            detailsRefreshTicks = retryDelay = Math.min(400, retryDelay * 2);
        }
        if (feedbackTicks > 0) feedbackTicks--;
        listAge++;
        boolean changed = refreshTicks > 0 && --refreshTicks == 0;
        if (changed || (listAge >= 200 && !roster.busy() && (screen == this
                || screen instanceof GroupBrowserScreen || screen instanceof GroupPickerScreen))) {
            refreshPlayers();
        }
        batches.removeIf(batch -> {
            if (!batch.expired()) return false;
            feedback(Component.translatable("gui.org-player-controller.batch.timeout", batch.label, batch.remaining()));
            return true;
        });
        if (!batches.isEmpty() && --batchCountdown <= 0 && !roster.busy()) {
            refreshPlayers();
            batchCountdown = batchInterval;
            batchInterval = Math.min(200, batchInterval * 2);
        }
        if (name != null && (changed || --detailsRefreshTicks <= 0) && !detail.busy()) fetchDetail(name);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int maxFirstRow() {
        return Math.max(0, (Math.ceilDiv(rowCount(), rowsPerPage()) - 1) * rowsPerPage());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        int last = this.maxFirstRow();
        if (last == 0 || vertical == 0) {
            return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        }
        if (isSplit() && mouseX > listPanelRight()) return false;
        movePage(vertical > 0 ? -1 : 1);
        return true;
    }

    Minecraft game() {
        return minecraft;
    }

    void rebuild() {
        rebuildWidgets();
    }

    void drawHead(GuiGraphicsExtractor context, PlayerRow player, int x, int y, int size) {
        var connection = this.minecraft.getConnection();
        PlayerInfo entry = connection == null ? null : connection.getPlayerInfo(player.name());
        PlayerFaceExtractor.extractRenderState(context, entry == null ? DefaultPlayerSkin.getDefaultSkin() : entry.getSkin(),
                x, y, size);
    }

    @Override
    protected void drawPanel(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        int centerX = this.listCenter();
        boolean split = this.isSplit();
        int left = centerX - 140;
        int top = this.height / 2 - 100;
        int listLeft = this.listPanelLeft();
        int listRight = this.listPanelRight();
        int bottom = this.listActionTop(top) + BUTTON_HEIGHT + PANEL_PADDING;
        context.fill(0, 0, this.width, this.height, 0x44000000);
        if (split) {
            int detailsLeft = this.width / 2 - 60;
            int detailsPaneLeft = listRight + FRAME_MARGIN;
            int bodyRight = detailsLeft + 258 + PANEL_PADDING;
            drawWindow(context, this.font, this.title, listLeft, top, bodyRight, bottom);
            drawInset(context, listLeft, top, listRight, bottom);
            drawInset(context, detailsPaneLeft, top, bodyRight, bottom);
            if (this.selectedDetails == null) {
                context.centeredText(this.font,
                        Component.translatable("gui.org-player-controller.select_player"),
                        detailsLeft + 130, top + 90, 0xFFDDDDDD);
            } else {
                this.selectedDetails.drawDetails(context, this.font, detailsLeft, top, true);
            }
        } else {
            drawWindow(context, font, title, listLeft, top + 11, listRight, bottom);
            drawInset(context, listLeft, top + 11, listRight, top + NARROW_ROW_TOP - PANEL_PADDING);
            drawInset(context, listLeft, top + NARROW_ROW_TOP - PANEL_PADDING, listRight, bottom);
        }

        String pages = (firstRow / rowsPerPage() + 1) + "/" + (maxFirstRow() / rowsPerPage() + 1);
        context.centeredText(font, shorten(font, pages, 34),
                listRight - PANEL_PADDING - 32, backPage.getY() + 4, 0xFFDDDDDD);
        if (this.players.isEmpty()) {
            Component emptyMessage = this.allPlayers.isEmpty() ? this.message
                    : Component.translatable("screen.org-player-controller.list.no_matches");
            context.centeredText(this.font, shorten(font, emptyMessage.getString(), listRight - listLeft - 12),
                    centerX, top + (split ? 115 : 125), 0xFFFFFFFF);
        }
        for (int row = 0; !split && row < this.rowsPerPage() && this.firstRow + row < this.players.size(); row++) {
            PlayerRow player = this.players.get(this.firstRow + row);
            int y = top + NARROW_ROW_TOP + row * BUTTON_ROW_STEP;
            context.fill(left + 9, y, centerX + 131, y + BUTTON_ROW_STEP - 1, row % 2 == 0 ? 0xFF4A4A4A : 0xFF414141);
            this.drawHead(context, player, left + 13, y + 2, 16);
            int textX = left + 34;
            context.text(this.font, shorten(this.font, player.name(), 94),
                    textX, y + 6, 0xFFFFFFFF, true);
            context.fill(centerX - 8, y + 8, centerX - 3, y + 13,
                    player.online() ? ONLINE : MUTED);
            context.text(this.font, filterLabel(player.online() ? Filter.ONLINE : Filter.OFFLINE),
                    centerX + 1, y + 6, player.online() ? ONLINE : MUTED, true);
            String group = player.groups().isEmpty() ? filterLabel(Filter.UNGROUPED).getString()
                    : String.join(", ", player.groups());
            if ((font.width(player.name()) > 94 || font.width(group) > 40)
                    && mouseX >= left + 9 && mouseX < centerX + 80 && mouseY >= y && mouseY < y + BUTTON_HEIGHT) {
                context.setTooltipForNextFrame(font, Component.literal(player.name() + " " + group), mouseX, mouseY);
            }
            context.text(this.font, shorten(font, group, 40),
                    centerX + 40, y + 6, 0xFFDDDDDD, true);
        }

        super.drawPanel(context, mouseX, mouseY, delta);
        this.drawOperationMessages(context, this.font, this.width, this.height - 3);
    }

    static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

}
