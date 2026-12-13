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
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.ButtonTextures;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.DirectionalLayoutWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Identifier;
import static com.ixce.orgplayercontroller.client.screen.PanelRenderer.*;

public final class PlayerListScreen extends Screen {

    private static final int NARROW_ROW_TOP = 65;
    private static final int SPLIT_ROW_TOP = 46;
    static final int MAX_BATCH_SIZE = 256;
    // Org increments the suffix after processing the last number.
    static final int MAX_BATCH_NUMBER = Integer.MAX_VALUE - 1;
    private static final ButtonTextures SEARCH_TEXTURES = new ButtonTextures(
            Identifier.ofVanilla("widget/text_field"), Identifier.ofVanilla("widget/text_field_highlighted"));
    private final List<ButtonWidget> detailsButtons = new ArrayList<>();
    enum Filter {
        ALL, ONLINE, OFFLINE, UNGROUPED
    }

    private Filter statusFilter = Filter.ALL;
    String selectedGroupFilter;
    String search = "";
    List<PlayerRow> allPlayers = List.of();
    private record GroupRow(String group, PlayerRow player) {}

    private List<GroupRow> groupRows = List.of();
    final Set<String> expandedGroups = new HashSet<>();
    private List<PlayerRow> players = List.of();
    private Text message = Text.empty();
    int firstRow;
    int refreshTicks;
    int batchRefreshTicks;
    final Set<String> pendingBatchPlayers = new HashSet<>();
    private int detailsRefreshTicks;
    private long feedbackExpiresAt;
    private final Deque<Text> operationMessages = new ArrayDeque<>();

    private final ClientRequests roster = new ClientRequests();
    private final ClientRequests detail = new ClientRequests();
    private String requestedName;
    private int listAge = 200;
    private int retryDelay = 20;
    int batchInterval = 20;
    int batchTotal;
    private int feedbackTicks;
    int batchCountdown;
    private boolean initialized;
    private String renameFrom;
    private String renameTo;

    private static PlayerListScreen ownerOf(Screen screen) {
        if (screen instanceof PlayerListScreen list) return list;
        return screen instanceof ControllerScreen child ? child.owner() : null;
    }

    public static void receiveGameMessage(Screen screen, Text message) {
        var owner = ownerOf(screen);
        if (owner == null || !(message.getContent() instanceof TranslatableTextContent text)) return;
        String key = text.getKey();
        boolean local = key.startsWith("gui.org-player-controller.");
        if (!local && (owner.feedbackTicks == 0 || !(key.startsWith("carpet.commands.playerManager.")
                || key.startsWith("carpet.commands.player.") || key.startsWith("commands.player.")))) return;
        if (key.equals("gui.org-player-controller.group_done")) owner.refreshTicks = 1;
        if (key.equals("gui.org-player-controller.rename_success") && owner.renameFrom != null
                && text.getArgs().length > 0 && owner.renameTo.equals(text.getArgs()[0])) {
            owner.renamed(owner.renameFrom, owner.renameTo);
        }
        owner.feedback(message);
    }

    void feedback(Text message) {
        if (operationMessages.size() == 3) operationMessages.removeFirst();
        operationMessages.addLast(message.copy());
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

    void drawOperationMessages(DrawContext context, TextRenderer renderer, int width, int bottom) {
        if (System.nanoTime() - this.feedbackExpiresAt >= 0) {
            this.operationMessages.clear();
        }
        if (this.operationMessages.isEmpty()) {
            return;
        }
        List<net.minecraft.text.OrderedText> lines = new ArrayList<>();
        int panelWidth = Math.min(340, width - 12);
        for (Text message : this.operationMessages) {
            lines.addAll(renderer.wrapLines(message, panelWidth - 12));
        }
        int lineHeight = renderer.fontHeight + 2;
        int y = bottom - Math.min(lines.size(), 3) * lineHeight - 8;
        int x = (width - panelWidth) / 2;
        context.fill(x, y, x + panelWidth, bottom, 0xEE18181B);
        y += 4;
        for (int index = Math.max(0, lines.size() - 3); index < lines.size(); index++) {
            context.drawText(renderer, lines.get(index), x + 6, y, 0xFFFFFFFF, true);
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

    public static boolean usesHoverOnlyButtons(Screen screen) {
        return ownerOf(screen) != null
                || (screen instanceof ConfirmScreen && screen.getClass().getEnclosingClass() == PlayerListScreen.class);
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
            this.clearAndInit();
        } else {
            this.client.setScreen(details);
        }
        this.fetchDetail(player.name());
    }

    public PlayerListScreen() {
        super(Text.translatable("screen.org-player-controller.title"));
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
        Text searchLabel = Text.translatable("gui.org-player-controller.search");
        TextFieldWidget searchField = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                controlLeft, searchTop, controlWidth - BUTTON_HEIGHT - 2, BUTTON_HEIGHT, searchLabel));
        searchField.setMaxLength(64);
        searchField.setPlaceholder(searchLabel);
        searchField.setText(this.search);
        ButtonWidget clearSearch = this.addDrawableChild(new ButtonWidget(
                controlRight - BUTTON_HEIGHT, searchTop, BUTTON_HEIGHT, BUTTON_HEIGHT, Text.literal("×"), button -> searchField.setText(""),
                narration -> Text.translatable("gui.org-player-controller.search_clear")) {
            @Override
            protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
                boolean highlighted = this.active && this.isHovered();
                context.drawGuiTexture(RenderPipelines.GUI_TEXTURED, SEARCH_TEXTURES.get(true, highlighted),
                        this.getX(), this.getY(), this.getWidth(), this.getHeight());
                this.drawMessage(context, PlayerListScreen.this.textRenderer, this.active ? 0xFFFFFFFF : 0xFFA0A0A0);
            }
        });
        clearSearch.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.search_clear")));
        clearSearch.active = !this.search.isEmpty();
        searchField.setChangedListener(query -> {
            clearSearch.active = !query.isEmpty();
            this.search = query;
            this.selectedGroupFilter = null;
            this.filterPlayers();
        });

        List<ButtonWidget> statusButtons = new ArrayList<>();
        int buttonGap = split ? 3 : 2;
        int buttonSpace = controlWidth - 3 * buttonGap;
        int buttonWidth = buttonSpace / 4;
        int extraPixels = buttonSpace % 4;
        int filterX = controlLeft;
        for (Filter filter : List.of(Filter.ALL, Filter.ONLINE, Filter.OFFLINE)) {
            int width = buttonWidth + (statusButtons.size() < extraPixels ? 1 : 0);
            ButtonWidget button = this.addDrawableChild(ButtonWidget.builder(filterLabel(filter), selected -> {
                this.statusFilter = filter;
                statusButtons.forEach(other -> other.active = other != selected);
                this.filterPlayers();
            }).dimensions(filterX, filterTop, width, BUTTON_HEIGHT).build());
            button.active = filter != this.statusFilter;
            statusButtons.add(button);
            filterX += width + buttonGap;
        }
        this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.group_browser"),
                button -> this.client.setScreen(new GroupBrowserScreen(this))
        ).dimensions(filterX, filterTop, buttonWidth, BUTTON_HEIGHT).build());

        this.detailsButtons.clear();
        for (int row = 0; row < this.rowsPerPage(); row++) {
            int visibleRow = row;
            ButtonWidget button = split ? new GroupListButton(controlLeft, top + SPLIT_ROW_TOP + row * BUTTON_ROW_STEP, controlWidth, visibleRow)
                    : ButtonWidget.builder(Text.translatable("gui.org-player-controller.manage"),
                            widget -> this.selectRow(this.firstRow + visibleRow))
                            .dimensions(controlRight - 43, top + NARROW_ROW_TOP + row * BUTTON_ROW_STEP, 43, BUTTON_HEIGHT).build();
            this.detailsButtons.add(this.addDrawableChild(button));
        }
        int actionTop = this.listActionTop(top);
        int actionWidth = (controlWidth - 2) / 2;
        ButtonWidget batch = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.batch.short"),
                button -> this.client.setScreen(new BatchPlayerScreen(this)))
                .dimensions(controlLeft, actionTop, actionWidth, BUTTON_HEIGHT).build());
        batch.active = this.canUseBatchCommand("spawn") || this.canUseBatchCommand("drop");
        batch.setTooltip(Tooltip.of(Text.translatable(batch.active
                ? "gui.org-player-controller.batch.open" : "gui.org-player-controller.batch.unavailable")));
        ButtonWidget schedules = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.schedule.global_open"),
                button -> this.client.setScreen(new ScheduleScreen(this, this, null)))
                .dimensions(controlRight - actionWidth, actionTop, actionWidth, BUTTON_HEIGHT).build());
        schedules.active = canUseCommand("playerManager", "schedule", "list");
        schedules.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.schedule.global_title")));

        if (split && this.selectedDetails != null) {
            this.selectedDetails.buildControls(this::addDrawableChild, this.textRenderer,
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
        if (!roster.send("list", "")) {
            setListError("unsupported");
        } else if (allPlayers.isEmpty()) {
            message = Text.translatable("screen.org-player-controller.list.loading");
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
        this.allPlayers = List.of();
        this.message = Text.translatable("screen.org-player-controller.list." + status);
        this.filterPlayers(false);
    }

    public static void receivePlayers(Screen screen, PlayerListNetwork.Response response) {
        PlayerListScreen list = ownerOf(screen);
        if (list == null) return;
        boolean single = list.detail.accepts(response.sequence());
        ClientRequests request = single ? list.detail : list.roster;
        if (!request.accepts(response.sequence())) return;
        List<PlayerRow> snapshot;
        try {
            String json = request.read(response.status(), response.json());
            if (json == null) return;
            snapshot = List.copyOf(PlayerListNetwork.Response.decodeRows(json));
        } catch (RuntimeException e) {
            String status = switch (response.status()) {
                case "denied", "too_large" -> response.status();
                default -> "error";
            };
            if (!single || status.equals("denied")) list.setListError(status);
            list.updateChild(screen, List.of());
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
        list.allPlayers = snapshot;
        if (list.batchRefreshTicks > 0) {
            int before = list.pendingBatchPlayers.size();
            for (PlayerRow player : snapshot) {
                if (player.online() && player.fake()) {
                    list.pendingBatchPlayers.remove(player.name().toLowerCase(Locale.ROOT));
                }
            }
            if (before != list.pendingBatchPlayers.size()) {
                list.batchInterval = 20;
                list.batchCountdown = 20;
                list.feedback(Text.translatable("gui.org-player-controller.batch.progress",
                        list.batchTotal - list.pendingBatchPlayers.size(), list.batchTotal));
            }
            if (list.pendingBatchPlayers.isEmpty()) {
                list.batchRefreshTicks = 0;
            }
        }
        list.message = Text.translatable("screen.org-player-controller.list.empty");
        if (changed) list.filterPlayers(false);
        if (screen == list && list.targetPlayerName != null) {
            String name = list.targetPlayerName;
            list.targetPlayerName = null;
            PlayerRow target = snapshot.stream()
                    .filter(player -> player.online() && player.fake() && player.name().equalsIgnoreCase(name))
                    .findFirst().orElse(null);
            if (target == null) {
                list.client.setScreen(null);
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

    private void mergeDetail(Screen screen, List<PlayerRow> rows) {
        PlayerRow current = rows.stream().filter(row -> row.name().equalsIgnoreCase(requestedName))
                .findFirst().orElse(null);
        int index = -1;
        for (int i = 0; i < allPlayers.size(); i++) {
            if (allPlayers.get(i).name().equalsIgnoreCase(requestedName)) {
                index = i;
                break;
            }
        }
        PlayerRow old = index < 0 ? null : allPlayers.get(index);
        if (old == null ? current != null : current == null || old.online() != current.online()
                || old.fake() != current.fake() || old.saved() != current.saved()
                || !old.comment().equals(current.comment()) || !old.groups().equals(current.groups())) {
            List<PlayerRow> merged = new ArrayList<>(allPlayers);
            if (current == null) merged.remove(index);
            else if (index < 0) merged.add(current);
            else merged.set(index, current);
            allPlayers = List.copyOf(merged);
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

    static Text filterLabel(Filter filter) {
        return Text.translatable("gui.org-player-controller.filter." + filter.name().toLowerCase(Locale.ROOT));
    }

    private void filterPlayers() {
        this.filterPlayers(true);
    }

    private void filterPlayers(boolean resetScroll) {
        Boolean online = statusFilter == Filter.ALL ? null : statusFilter == Filter.ONLINE;
        players = ControllerLogic.players(allPlayers, online, selectedGroupFilter, search, groupLabel(""));
        if (isSplit()) this.rebuildGroupRows();
        this.firstRow = resetScroll ? 0 : Math.min(this.firstRow, this.maxFirstRow());
        this.updateRowButtons();
    }

    private int rowsPerPage() {
        return this.isSplit() ? 7 : VISIBLE_ROWS;
    }

    private int listActionTop(int top) {
        return top + (this.isSplit() ? SPLIT_ROW_TOP : NARROW_ROW_TOP) + this.rowsPerPage() * BUTTON_ROW_STEP;
    }

    private String groupLabel(String name) {
        return name.isEmpty() ? filterLabel(Filter.UNGROUPED).getString() : name;
    }

    private static String trimPlayerName(TextRenderer renderer, String name, int width) {
        if (renderer.getWidth(name) <= width) {
            return name;
        }
        String tail = "…" + renderer.trimToWidth(name, width / 3, true);
        return renderer.trimToWidth(name, width - renderer.getWidth(tail)) + tail;
    }

    private final class GroupListButton extends ButtonWidget {
        private final int row;

        @Override
        public boolean isSelected() {
            int index = PlayerListScreen.this.firstRow + this.row;
            if (index < PlayerListScreen.this.groupRows.size() && PlayerListScreen.this.groupRows.get(index).player() == null) {
                return this.isHovered();
            }
            return super.isSelected();
        }

        private GroupListButton(int x, int y, int width, int row) {
            super(x, y, width, BUTTON_HEIGHT, Text.empty(),
                    button -> PlayerListScreen.this.selectRow(PlayerListScreen.this.firstRow + row),
                    DEFAULT_NARRATION_SUPPLIER);
            this.row = row;
        }

        @Override
        protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
            GroupRow entry = PlayerListScreen.this.groupRows.get(PlayerListScreen.this.firstRow + this.row);
            if (entry.player() == null) {
                super.renderWidget(context, mouseX, mouseY, delta);
                return;
            }
            int background = this.isHovered() ? 0xFF4D4C60 : 0xFF303036;
            context.fill(this.getX(), this.getY(), this.getX() + this.getWidth(), this.getY() + this.getHeight(), background);
            if (this.isHovered()) {
                context.drawBorder(this.getX(), this.getY(), this.getWidth(), this.getHeight(), 0xFFFFFFFF);
            } else {
                int bottom = this.getY() + this.getHeight();
                context.fill(this.getX(), bottom - 1, this.getX() + this.getWidth(), bottom, 0xFF888891);
            }
            this.drawMessage(context, PlayerListScreen.this.textRenderer, 0xFFF3F3F3);
        }

        @Override
        public void drawMessage(DrawContext context, TextRenderer renderer, int color) {
            GroupRow entry = PlayerListScreen.this.groupRows.get(PlayerListScreen.this.firstRow + this.row);
            int left = this.getX();
            int y = this.getY() + (this.getHeight() - renderer.fontHeight) / 2;
            PlayerRow player = entry.player();
            if (player == null) {
                String arrow = PlayerListScreen.this.expandedGroups.contains(entry.group()) ? "▼" : "▶";
                context.drawTextWithShadow(renderer, renderer.trimToWidth(groupLabel(entry.group()), this.getWidth() - 24),
                        left + 5, y, color);
                context.drawTextWithShadow(renderer, arrow, left + this.getWidth() - 5 - renderer.getWidth(arrow), y, color);
                return;
            }

            String status = filterLabel(player.online() ? Filter.ONLINE : Filter.OFFLINE).getString();
            int statusWidth = renderer.getWidth(status);
            int nameWidth = this.getWidth() - 19 - statusWidth;
            String name = trimPlayerName(renderer, player.name(), player.comment().isEmpty() ? nameWidth : Math.min(52, nameWidth));
            int statusX = left + 9 + renderer.getWidth(name) + 5;
            context.drawTextWithShadow(renderer, name, left + 9, y, color);
            context.drawTextWithShadow(renderer, status, statusX, y, player.online() ? 0xFF77E354 : 0xFFDDDDDD);
            int commentX = statusX + statusWidth + 5;
            String comment = renderer.trimToWidth(player.comment(), left + this.getWidth() - 5 - commentX);
            context.drawTextWithShadow(renderer, comment, commentX, y, color);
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
            rows.add(new GroupRow(name, null));
            if (this.expandedGroups.contains(name)) {
                for (PlayerRow player : members) {
                    rows.add(new GroupRow(name, player));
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
        for (int row = 0; row < this.detailsButtons.size(); row++) {
            int index = this.firstRow + row;
            ButtonWidget details = this.detailsButtons.get(row);
            details.visible = index < this.rowCount();
            if (details.visible) {
                if (this.isSplit()) {
                    GroupRow entry = this.groupRows.get(index);
                    PlayerRow player = entry.player();
                    Text label = player == null ? Text.literal(this.groupLabel(entry.group()))
                            : Text.literal(player.name() + " ").append(filterLabel(player.online() ? Filter.ONLINE : Filter.OFFLINE))
                                    .append(" ").append(player.comment());
                    details.setMessage(label);
                    details.setTooltip(player == null ? null : Tooltip.of(Text.literal(player.name())));
                    details.active = true;
                } else {
                    details.setMessage(Text.translatable("gui.org-player-controller.manage"));
                    details.setTooltip(Tooltip.of(Text.literal(this.players.get(index).name())));
                    details.active = true;
                }
            }
        }
    }

    void confirmRemove(PlayerDetailsScreen details, PlayerRow player) {
        this.showConfirmation(confirmed -> {
            this.client.setScreen(this.selectedDetails == details ? this : details);
            if (confirmed) {
                this.sendCommand("playerManager remove " + StringArgumentType.escapeIfRequired(player.name()));
            }
        }, Text.translatable("gui.org-player-controller.remove"),
                Text.translatable("gui.org-player-controller.remove.confirm", player.name()));
    }

    void showConfirmation(BooleanConsumer action, Text title, Text message) {
        this.client.setScreen(new ConfirmScreen(action, title, message) {
            @Override
            protected void addButtons(DirectionalLayoutWidget buttons) {
                super.addButtons(buttons);
                buttons.forEachChild(button -> button.setHeight(BUTTON_HEIGHT));
            }
            @Override
            public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
                super.renderBackground(context, mouseX, mouseY, delta);
                int left = this.layout.getX() - PANEL_PADDING;
                int top = this.layout.getY() - PANEL_PADDING;
                int right = this.layout.getX() + this.layout.getWidth() + PANEL_PADDING;
                int bottom = this.layout.getY() + this.layout.getHeight() + PANEL_PADDING;
                drawFrame(context, left, top - FRAME_MARGIN, right, bottom);
                drawInset(context, left, top, right, bottom);
            }
        });
    }

    void sendCommand(String command) {
        var connection = this.client.getNetworkHandler();
        if (connection != null) {
            if (feedbackTicks == 0) {
                this.operationMessages.clear();
            }
            this.feedbackTicks = 80;
            if (!command.startsWith("playerManager schedule ") && !command.startsWith("player ")) {
                this.refreshTicks = 5;
            } else {
                detailsRefreshTicks = 4;
            }
            connection.sendChatCommand(command);
        }
    }

    boolean permitted(ButtonWidget button, String... path) {
        boolean allowed = canUseCommand(path);
        if (!allowed) button.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.no_permission")));
        return allowed;
    }

    boolean canUseCommand(String... path) {
        var connection = this.client.getNetworkHandler();
        if (connection == null) {
            return false;
        }
        CommandNode<?> node = connection.getCommandDispatcher().getRoot();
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
        Screen screen = client.currentScreen;
        String name = activeName(screen);
        if (roster.tickTimeout()) {
            setListError("error");
            updateChild(screen, List.of());
        }
        if (detail.tickTimeout()) {
            if (requestedName.equalsIgnoreCase(name)) updateChild(screen, List.of());
            detailsRefreshTicks = retryDelay = Math.min(400, retryDelay * 2);
        }
        if (feedbackTicks > 0) feedbackTicks--;
        listAge++;
        boolean changed = refreshTicks > 0 && --refreshTicks == 0;
        if (changed || (listAge >= 200 && !roster.busy() && (screen == this
                || screen instanceof GroupBrowserScreen || screen instanceof GroupPickerScreen))) {
            refreshPlayers();
        }
        if (batchRefreshTicks > 0 && --batchRefreshTicks == 0) {
            feedback(Text.translatable("gui.org-player-controller.batch.timeout", pendingBatchPlayers.size()));
            pendingBatchPlayers.clear();
        }
        if (batchRefreshTicks > 0 && --batchCountdown <= 0 && !roster.busy()) {
            refreshPlayers();
            batchCountdown = batchInterval;
            batchInterval = Math.min(200, batchInterval * 2);
        }
        if (name != null && (changed || --detailsRefreshTicks <= 0) && !detail.busy()) fetchDetail(name);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private int maxFirstRow() {
        int visible = this.rowsPerPage();
        return Math.max(0, this.isSplit() ? this.rowCount() - visible
                : (Math.ceilDiv(this.rowCount(), visible) - 1) * visible);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        int last = this.maxFirstRow();
        if (last == 0 || vertical == 0) {
            return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        }
        int step = this.isSplit() ? 1 : this.rowsPerPage();
        int next = (this.firstRow / step + (vertical > 0 ? -1 : 1)) * step;
        this.firstRow = Math.clamp(next, 0, last);
        this.updateRowButtons();
        return true;
    }

    MinecraftClient game() {
        return client;
    }

    void rebuild() {
        clearAndInit();
    }

    void drawHead(DrawContext context, PlayerRow player, int x, int y, int size) {
        var connection = this.client.getNetworkHandler();
        PlayerListEntry entry = connection == null ? null : connection.getPlayerListEntry(player.name());
        PlayerSkinDrawer.draw(context, entry == null ? DefaultSkinHelper.getSteve() : entry.getSkinTextures(),
                x, y, size);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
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
            drawWindow(context, this.textRenderer, this.title, listLeft, top, bodyRight, bottom);
            drawInset(context, listLeft, top, listRight, bottom);
            drawInset(context, detailsPaneLeft, top, bodyRight, bottom);
            if (this.selectedDetails == null) {
                context.drawCenteredTextWithShadow(this.textRenderer,
                        Text.translatable("gui.org-player-controller.select_player"),
                        detailsLeft + 130, top + 90, 0xFFDDDDDD);
            } else {
                this.selectedDetails.drawDetails(context, this.textRenderer, detailsLeft, top, true);
            }
        } else {
            drawFrame(context, listLeft, top, listRight, bottom);
            context.drawText(this.textRenderer, this.title, left + 10, top + 5, 0xFF202020, false);
            drawInset(context, listLeft, top + 11, listRight, top + NARROW_ROW_TOP - PANEL_PADDING);
            drawInset(context, listLeft, top + NARROW_ROW_TOP - PANEL_PADDING, listRight, bottom);
        }

        if (this.players.isEmpty()) {
            Text emptyMessage = this.allPlayers.isEmpty() ? this.message
                    : Text.translatable("screen.org-player-controller.list.no_matches");
            context.drawCenteredTextWithShadow(this.textRenderer, emptyMessage, centerX, top + (split ? 115 : 105), 0xFFFFFFFF);
        }
        for (int row = 0; !split && row < this.rowsPerPage() && this.firstRow + row < this.players.size(); row++) {
            PlayerRow player = this.players.get(this.firstRow + row);
            int y = top + NARROW_ROW_TOP + row * BUTTON_ROW_STEP;
            context.fill(left + 9, y, centerX + 131, y + BUTTON_ROW_STEP - 1, row % 2 == 0 ? 0xFF4A4A4A : 0xFF414141);
            this.drawHead(context, player, left + 13, y + 2, 16);
            int textX = left + 34;
            context.drawText(this.textRenderer, trimPlayerName(this.textRenderer, player.name(), 94),
                    textX, y + 6, 0xFFFFFFFF, true);
            context.fill(centerX - 8, y + 8, centerX - 3, y + 13,
                    player.online() ? 0xFF77E354 : 0xFFB5B5B5);
            context.drawText(this.textRenderer, filterLabel(player.online() ? Filter.ONLINE : Filter.OFFLINE),
                    centerX + 1, y + 6, 0xFFFFFFFF, true);
            String group = player.groups().isEmpty() ? filterLabel(Filter.UNGROUPED).getString()
                    : String.join(", ", player.groups());
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(group, 40),
                    centerX + 40, y + 6, 0xFFDDDDDD, true);
        }

        super.render(context, mouseX, mouseY, delta);
        this.drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
    }

    static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

}
