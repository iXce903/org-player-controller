
package com.ixce.orgplayercontroller.client.screen;

import com.ixce.orgplayercontroller.PlayerListNetwork;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerLocation;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.ixce.orgplayercontroller.PlayerListNetwork.ScheduleRow;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.CommandNode;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.TreeMap;
import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.client.gui.tooltip.Tooltip;
import org.carpetorgaddition.periodic.fakeplayer.FakePlayerStartupAction;
import net.minecraft.client.gui.screen.ConfirmScreen;
import net.minecraft.client.gui.screen.ButtonTextures;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.DirectionalLayoutWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public final class PlayerListScreen extends Screen {

    private static final int VISIBLE_ROWS = 4;
    private static final int FRAME_MARGIN = 3;
    private static final int BUTTON_HEIGHT = 16;
    private static final int BUTTON_ROW_STEP = BUTTON_HEIGHT + 4;
    private static final int PANEL_PADDING = FRAME_MARGIN + 3;
    private static final int NARROW_ROW_TOP = 65;
    private static final int SPLIT_ROW_TOP = 46;
    private static final int MAX_BATCH_SIZE = 256;
    // Org increments the suffix after processing the last number.
    private static final int MAX_BATCH_NUMBER = Integer.MAX_VALUE - 1;
    private static final ButtonTextures SEARCH_TEXTURES = new ButtonTextures(
            Identifier.ofVanilla("widget/text_field"), Identifier.ofVanilla("widget/text_field_highlighted"));
    private final List<ButtonWidget> detailsButtons = new ArrayList<>();
    private enum Filter {
        ALL, ONLINE, OFFLINE, UNGROUPED
    }

    private Filter statusFilter = Filter.ALL;
    private String selectedGroupFilter;
    private String search = "";
    private List<PlayerRow> allPlayers = List.of();
    private record GroupRow(String group, PlayerRow player) {}

    private List<GroupRow> groupRows = List.of();
    private final Set<String> expandedGroups = new HashSet<>();
    private List<PlayerRow> players = List.of();
    private Text message = Text.empty();
    private int firstRow;
    private int refreshTicks;
    private int batchRefreshTicks;
    private final Set<String> pendingBatchPlayers = new HashSet<>();
    private int detailsRefreshTicks;
    private long feedbackExpiresAt;
    private final Deque<Text> operationMessages = new ArrayDeque<>();

    public static void receiveGameMessage(Screen screen, Text message) {
        PlayerListScreen owner;
        if (screen instanceof PlayerListScreen list) {
            owner = list;
        } else if (screen instanceof BatchPlayerScreen batch) {
            owner = batch.owner();
        } else if (screen instanceof GroupBrowserScreen groups) {
            owner = groups.owner();
        } else if (screen instanceof ModifyScreen modify) {
            owner = modify.owner();
        } else if (screen instanceof PlayerControlScreen control) {
            owner = control.owner();
        } else if (screen instanceof ScheduleScreen schedule) {
            owner = schedule.owner();
        } else if (screen instanceof PlayerDetailsScreen details) {
            owner = details.owner();
        } else {
            return;
        }
        if (owner.refreshTicks > 0) {
            if (owner.operationMessages.size() == 3) {
                owner.operationMessages.removeFirst();
            }
            owner.operationMessages.addLast(message.copy());
            owner.feedbackExpiresAt = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
        }
    }

    private void drawOperationMessages(DrawContext context, TextRenderer renderer, int width, int bottom) {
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
    private PlayerDetailsScreen selectedDetails;

    public static void clearRememberedPlayer() {
        lastPlayerName = null;
    }

    public static boolean usesHoverOnlyButtons(Screen screen) {
        return screen instanceof PlayerListScreen || screen instanceof PlayerDetailsScreen || screen instanceof BatchPlayerScreen
                || screen instanceof GroupBrowserScreen || screen instanceof GroupPickerScreen || screen instanceof PlayerControlScreen
                || screen instanceof ModifyScreen || screen instanceof ScheduleScreen
                || (screen instanceof ConfirmScreen && screen.getClass().getEnclosingClass() == PlayerListScreen.class);
    }

    private boolean isSplit() {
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
        PlayerDetailsScreen details = new PlayerDetailsScreen(player);
        if (this.isSplit()) {
            this.selectedDetails = details;
            this.clearAndInit();
        } else {
            this.client.setScreen(details);
        }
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
                button -> this.client.setScreen(new GroupBrowserScreen())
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
                button -> this.client.setScreen(new BatchPlayerScreen()))
                .dimensions(controlLeft, actionTop, actionWidth, BUTTON_HEIGHT).build());
        batch.active = this.canUseBatchCommand("spawn") || this.canUseBatchCommand("drop");
        batch.setTooltip(Tooltip.of(Text.translatable(batch.active
                ? "gui.org-player-controller.batch.open" : "gui.org-player-controller.batch.unavailable")));
        ButtonWidget schedules = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.schedule.global_open"),
                button -> this.client.setScreen(new ScheduleScreen(this, null)))
                .dimensions(controlRight - actionWidth, actionTop, actionWidth, BUTTON_HEIGHT).build());
        schedules.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.schedule.global_title")));

        if (split && this.selectedDetails != null) {
            this.selectedDetails.buildControls(this::addDrawableChild, this.textRenderer,
                    this.width / 2 - 60, top);
        }
        this.filterPlayers(false);
        this.refreshPlayers();
    }

    private static int nextRequest;
    private int pendingRequest;
    private int requestTimeout;
    private StringBuilder partialListJson;

    private void refreshPlayers() {
        this.partialListJson = null;
        if (!ClientPlayNetworking.canSend(PlayerListNetwork.Request.ID)) {
            this.setListError("unsupported");
            return;
        }
        this.pendingRequest = ++nextRequest;
        this.requestTimeout = 100;
        if (this.allPlayers.isEmpty()) {
            this.message = Text.translatable("screen.org-player-controller.list.loading");
        }
        ClientPlayNetworking.send(new PlayerListNetwork.Request(this.pendingRequest));
    }

    private void setListError(String status) {
        this.requestTimeout = 0;
        this.partialListJson = null;
        this.allPlayers = List.of();
        this.message = Text.translatable("screen.org-player-controller.list." + status);
        this.filterPlayers(false);
    }

    public static void receivePlayers(Screen screen, PlayerListNetwork.Response response) {
        PlayerListScreen list;
        if (screen instanceof PlayerListScreen current) {
            list = current;
        } else if (screen instanceof BatchPlayerScreen batch) {
            list = batch.owner();
        } else if (screen instanceof GroupBrowserScreen groups) {
            list = groups.owner();
        } else if (screen instanceof GroupPickerScreen picker) {
            list = picker.owner();
        } else if (screen instanceof ModifyScreen modify) {
            list = modify.owner();
        } else if (screen instanceof PlayerControlScreen control) {
            list = control.owner();
        } else if (screen instanceof ScheduleScreen schedule) {
            list = schedule.owner();
        } else if (screen instanceof PlayerDetailsScreen details) {
            list = details.owner();
        } else {
            return;
        }
        if (list.requestTimeout == 0 || list.pendingRequest != response.sequence()) {
            return;
        }
        if ("part".equals(response.status())) {
            if (list.partialListJson == null) {
                list.partialListJson = new StringBuilder();
            }
            list.partialListJson.append(response.json());
            list.requestTimeout = 100;
            return;
        }
        list.requestTimeout = 0;
        List<PlayerRow> snapshot;
        if ("ok".equals(response.status())) {
            snapshot = response.rows();
        } else if ("complete".equals(response.status()) && list.partialListJson != null
                && Integer.toString(list.partialListJson.length()).equals(response.json())) {
            snapshot = PlayerListNetwork.Response.decodeRows(list.partialListJson.toString());
        } else {
            list.setListError("denied".equals(response.status()) ? "denied" : "error");
            list.updateChild(screen, List.of());
            return;
        }
        list.partialListJson = null;
        list.allPlayers = snapshot;
        if (list.batchRefreshTicks > 0) {
            for (PlayerRow player : snapshot) {
                if (player.online() && player.fake()) {
                    list.pendingBatchPlayers.remove(player.name().toLowerCase(Locale.ROOT));
                }
            }
            if (list.pendingBatchPlayers.isEmpty()) {
                list.batchRefreshTicks = 0;
            }
        }
        list.message = Text.translatable("screen.org-player-controller.list.empty");
        list.filterPlayers(false);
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
        list.updateChild(screen, snapshot);
    }

    public static void receiveSchedules(Screen screen, PlayerListNetwork.ScheduleResponse response) {
        if (screen instanceof ScheduleScreen schedule && schedule.scheduleRequestTimeout > 0
                && schedule.pendingScheduleRequest == response.sequence()) {
            schedule.updateSchedules(response);
        }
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
            control.updateButtons();
        } else if (screen instanceof ScheduleScreen schedule) {
            schedule.updatePlayer(snapshot);
        } else if (screen instanceof PlayerDetailsScreen details) {
            details.updatePlayer(snapshot);
        }
    }

    private static Text filterLabel(Filter filter) {
        return Text.translatable("gui.org-player-controller.filter." + filter.name().toLowerCase(Locale.ROOT));
    }

    private void filterPlayers() {
        this.filterPlayers(true);
    }

    private void filterPlayers(boolean resetScroll) {
        String query = this.search.strip().toLowerCase(Locale.ROOT);
        this.players = this.allPlayers.stream()
                .filter(player -> this.statusFilter == Filter.ALL || player.online() == (this.statusFilter == Filter.ONLINE))
                .filter(player -> this.selectedGroupFilter != null
                        ? player.groups().contains(this.selectedGroupFilter)
                        : player.name().toLowerCase(Locale.ROOT).contains(query)
                                || player.comment().toLowerCase(Locale.ROOT).contains(query)
                                || player.groups().stream().anyMatch(name -> name.toLowerCase(Locale.ROOT).contains(query))
                                || (player.groups().isEmpty() && this.groupLabel("").toLowerCase(Locale.ROOT).contains(query)))
                .toList();
        this.rebuildGroupRows();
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

    private void confirmRemove(PlayerDetailsScreen details, PlayerRow player) {
        this.showConfirmation(confirmed -> {
            this.client.setScreen(this.selectedDetails == details ? this : details);
            if (confirmed) {
                this.sendCommand("playerManager remove " + StringArgumentType.escapeIfRequired(player.name()));
            }
        }, Text.translatable("gui.org-player-controller.remove"),
                Text.translatable("gui.org-player-controller.remove.confirm", player.name()));
    }

    private void showConfirmation(BooleanConsumer action, Text title, Text message) {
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

    private void sendCommand(String command) {
        var connection = this.client.getNetworkHandler();
        if (connection != null) {
            if (this.refreshTicks == 0) {
                this.operationMessages.clear();
            }
            this.refreshTicks = 80;
            connection.sendChatCommand(command);
        }
    }

    private boolean canUseCommand(String... path) {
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

    private boolean canUseBatchCommand(String action) {
        return this.canUseCommand("playerManager", "batch", "prefix", "start", "end", action);
    }

    @Override
    public void tick() {
        if (this.requestTimeout > 0 && --this.requestTimeout == 0) {
            this.setListError("error");
            this.updateChild(this.client.currentScreen, List.of());
        }
        if (this.refreshTicks > 0 && --this.refreshTicks % 10 == 0
                && (this.requestTimeout == 0 || this.refreshTicks == 0)) {
            this.refreshPlayers();
        }
        if (this.batchRefreshTicks > 0 && --this.batchRefreshTicks % 20 == 0) {
            if (this.refreshTicks == 0 && this.requestTimeout == 0) {
                this.refreshPlayers();
            }
            if (this.batchRefreshTicks == 0) {
                this.pendingBatchPlayers.clear();
            }
        }
        Screen screen = this.client.currentScreen;
        PlayerDetailsScreen details = screen instanceof PlayerDetailsScreen current ? current
                : screen == this && this.isSplit() ? this.selectedDetails : null;
        if (details != null) {
            if (++this.detailsRefreshTicks >= 20) {
                this.detailsRefreshTicks = 0;
                if (this.refreshTicks == 0 && this.requestTimeout == 0) {
                    this.refreshPlayers();
                }
            }
        } else {
            this.detailsRefreshTicks = 0;
        }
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

    private void drawHead(DrawContext context, PlayerRow player, int x, int y, int size) {
        var connection = this.client.getNetworkHandler();
        PlayerListEntry entry = connection == null ? null : connection.getPlayerListEntry(player.name());
        PlayerSkinDrawer.draw(context, entry == null ? DefaultSkinHelper.getSteve() : entry.getSkinTextures(),
                x, y, size);
    }

    private static void drawFrame(DrawContext context, int bodyLeft, int top, int bodyRight, int bodyBottom) {
        int left = bodyLeft - FRAME_MARGIN;
        int right = bodyRight + FRAME_MARGIN;
        int bottom = bodyBottom + FRAME_MARGIN;
        context.fill(left - 1, top - 1, right + 1, bottom + 1, 0xFF202024);
        context.fill(left, top, right, bottom, 0xFFC4C4C4);
        context.fill(left, top, right, top + 2, 0xFFE3E3E3);
    }

    private static void drawInset(DrawContext context, int left, int top, int right, int bottom) {
        context.fill(left, top, right, bottom, 0xFF191919);
        context.fill(left + 2, top + 2, right - 2, bottom - 2, 0xFF696969);
        context.fill(left + 3, top + 3, right - 3, bottom - 3, 0xFF333333);
        context.fill(left + 2, top + 2, right - 2, top + 3, 0xFFC9C9C9);
    }

    private static void drawWindow(DrawContext context, TextRenderer renderer, Text title,
                                   int left, int bodyTop, int right, int bottom) {
        drawFrame(context, left, bodyTop - 16, right, bottom);
        String caption = renderer.trimToWidth(title.getString(), right - left + 2 * FRAME_MARGIN - 16);
        context.drawText(renderer, caption, left - FRAME_MARGIN + 8, bodyTop - 11, 0xFF202020, false);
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

    private final class BatchPlayerScreen extends Screen {
        private TextFieldWidget prefix;
        private TextFieldWidget start;
        private TextFieldWidget end;
        private ButtonWidget spawn;
        private ButtonWidget drop;
        private Text preview = Text.empty();

        private BatchPlayerScreen() {
            super(Text.translatable("gui.org-player-controller.batch.open"));
        }

        private PlayerListScreen owner() {
            return PlayerListScreen.this;
        }

        @Override
        protected void init() {
            int left = this.width / 2 - 126;
            int top = this.height / 2 - 54;
            this.prefix = this.addField(this.prefix, left, top + 23, 252,
                    PacketByteBuf.DEFAULT_MAX_STRING_LENGTH - 64, "prefix");
            this.prefix.setTextPredicate(value -> value.chars().allMatch(c -> StringReader.isAllowedInUnquotedString((char) c)));
            this.start = this.addField(this.start, left, top + 43, 124, 10, "start");
            this.end = this.addField(this.end, left + 128, top + 43, 124, 10, "end");
            this.start.setTextPredicate(value -> value.matches("[0-9]*"));
            this.end.setTextPredicate(value -> value.matches("[0-9]*"));
            this.spawn = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.batch.spawn"),
                    button -> this.spawnBatch()).dimensions(left, top + 81, 82, BUTTON_HEIGHT).build());
            this.spawn.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.batch.spawn_location")));
            this.drop = this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.batch.drop"),
                    button -> this.confirmDrop()).dimensions(left + 85, top + 81, 82, BUTTON_HEIGHT).build());
            this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                    .dimensions(left + 170, top + 81, 82, BUTTON_HEIGHT).build());
            this.prefix.setChangedListener(value -> this.updatePreview());
            this.start.setChangedListener(value -> this.updatePreview());
            this.end.setChangedListener(value -> this.updatePreview());
            this.updatePreview();
        }

        private TextFieldWidget addField(TextFieldWidget previous, int x, int y, int width, int maxLength, String key) {
            Text label = Text.translatable("gui.org-player-controller.batch." + key);
            TextFieldWidget field = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                    x, y, width, BUTTON_HEIGHT, label));
            field.setMaxLength(maxLength);
            field.setPlaceholder(label);
            if (previous != null) {
                field.setText(previous.getText());
            }
            return field;
        }

        private int number(TextFieldWidget field) {
            String value = field.getText();
            long number = value.isEmpty() ? 0 : Long.parseLong(value);
            return number <= MAX_BATCH_NUMBER ? (int) number : 0;
        }

        private void updatePreview() {
            int first = this.number(this.start);
            int last = this.number(this.end);
            int count = Math.abs(last - first) + 1;
            boolean numbersEntered = !this.start.getText().isEmpty() && !this.end.getText().isEmpty();
            boolean valid = numbersEntered && first > 0 && last > 0 && count <= MAX_BATCH_SIZE
                    && !this.prefix.getText().isEmpty();
            boolean canSpawn = this.owner().canUseBatchCommand("spawn");
            boolean canDrop = this.owner().canUseBatchCommand("drop");
            this.spawn.active = valid && canSpawn;
            this.drop.active = valid && canDrop;
            if (!canSpawn && !canDrop) {
                this.preview = Text.translatable("gui.org-player-controller.batch.unavailable");
            } else if (numbersEntered && (first == 0 || last == 0)) {
                this.preview = Text.translatable("gui.org-player-controller.batch.invalid_range", MAX_BATCH_NUMBER);
            } else if (numbersEntered && count > MAX_BATCH_SIZE) {
                this.preview = Text.translatable("gui.org-player-controller.batch.limit", MAX_BATCH_SIZE);
            } else if (valid) {
                String prefix = this.namePrefix();
                this.preview = Text.translatable("gui.org-player-controller.batch.preview",
                        count, prefix + Math.min(first, last), prefix + Math.max(first, last));
            } else {
                this.preview = Text.empty();
            }
        }

        private String namePrefix() {
            String prefix = this.prefix.getText();
            return prefix.endsWith("_") ? prefix : prefix + "_";
        }

        private String command(String action, int first, int last) {
            return "playerManager batch " + this.prefix.getText() + " " + first + " " + last + " " + action;
        }

        private void spawnBatch() {
            PlayerListScreen list = this.owner();
            if (!list.canUseBatchCommand("spawn")) {
                this.updatePreview();
                return;
            }
            int first = this.number(this.start);
            int last = this.number(this.end);
            String namePrefix = this.namePrefix().toLowerCase(Locale.ROOT);
            for (int number = Math.min(first, last); number <= Math.max(first, last); number++) {
                list.pendingBatchPlayers.add(namePrefix + number);
            }
            list.sendCommand(this.command("spawn", first, last));
            list.batchRefreshTicks = 1300;
            list.expandedGroups.add("");
            this.close();
            receiveGameMessage(list, Text.translatable("gui.org-player-controller.batch.spawn_submitted"));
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
                this.client.setScreen(this);
                if (confirmed && list.canUseBatchCommand("drop")) {
                    list.sendCommand(command);
                    receiveGameMessage(this, Text.translatable("gui.org-player-controller.batch.drop_submitted"));
                }
            }, Text.translatable("gui.org-player-controller.batch.drop"),
                    Text.translatable("gui.org-player-controller.batch.drop_confirm",
                            prefix + Math.min(first, last), prefix + Math.max(first, last)));
        }

        @Override
        public void tick() {
            this.owner().tick();
        }

        @Override
        public boolean shouldPause() {
            return false;
        }

        @Override
        public void close() {
            this.client.setScreen(this.owner());
        }

        @Override
        public void render(DrawContext context, int mouseX, int mouseY, float delta) {
            int left = this.width / 2 - 126;
            int top = this.height / 2 - 54;
            context.fill(0, 0, this.width, this.height, 0x44000000);
            drawWindow(context, this.textRenderer, this.title, left - PANEL_PADDING, top,
                    left + 252 + PANEL_PADDING, top + 103);
            drawInset(context, left - PANEL_PADDING, top, left + 252 + PANEL_PADDING, top + 103);
            context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.batch.drop_hint"),
                    left, top + 8, 0xFFDDDDDD, false);
            context.drawText(this.textRenderer, this.textRenderer.trimToWidth(this.preview.getString(), 252),
                    left, top + 66, 0xFFDDDDDD, false);
            super.render(context, mouseX, mouseY, delta);
            this.owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
        }
    }

    private final class GroupBrowserScreen extends Screen {
        private String group;
        private List<PlayerRow> members = List.of();
        private String renameDraft = "";
        private String pendingName;
        private int groupPage;
        private int memberPage;
        private int groupPages;
        private int memberPages;

        private GroupBrowserScreen() {
            super(Text.translatable("gui.org-player-controller.group_browser_title"));
        }

        private PlayerListScreen owner() {
            return PlayerListScreen.this;
        }

        @Override
        protected void init() {
            int left = this.width / 2 - 102;
            int top = this.height / 2 - 90;
            Map<String, Integer> counts = new TreeMap<>();
            for (PlayerRow player : PlayerListScreen.this.allPlayers) {
                for (String name : player.groups()) {
                    counts.merge(name, 1, Integer::sum);
                }
            }
            List<String> groups = List.copyOf(counts.keySet());
            if (this.pendingName != null && counts.containsKey(this.pendingName) && !counts.containsKey(this.group)) {
                this.group = this.pendingName;
                this.pendingName = null;
                this.renameDraft = "";
                this.groupPage = groups.indexOf(this.group) / VISIBLE_ROWS;
                this.memberPage = 0;
            } else if (this.group == null || !counts.containsKey(this.group)) {
                this.group = groups.isEmpty() ? null : groups.getFirst();
                this.memberPage = 0;
            }
            this.members = this.group == null ? List.of() : PlayerListScreen.this.allPlayers.stream()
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

            boolean ready = PlayerListScreen.this.refreshTicks == 0;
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
                        PlayerListScreen list = PlayerListScreen.this;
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
                PlayerListScreen.this.sendCommand("opcRenameGroup " + quote(this.group) + " " + quote(this.pendingName));
                button.active = false;
            }).dimensions(left + 138, top + 155, 64, BUTTON_HEIGHT).build());
            rename.active = ready && this.group != null && !this.renameDraft.isBlank();
            newName.setChangedListener(value -> {
                this.renameDraft = value;
                rename.active = PlayerListScreen.this.refreshTicks == 0 && this.group != null && !value.isBlank();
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
            PlayerListScreen.this.sendCommand("opcGroup " + action + " " + quote(this.group));
            this.clearAndInit();
        }

        private void updateMembers() {
            this.clearAndInit();
            if (PlayerListScreen.this.refreshTicks == 0) {
                this.pendingName = null;
            }
        }

        @Override
        public void tick() {
            PlayerListScreen.this.tick();
        }

        @Override
        public boolean shouldPause() {
            return false;
        }

        @Override
        public void close() {
            this.client.setScreen(PlayerListScreen.this);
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
                PlayerListScreen.this.drawHead(context, player, memberLeft + 3, y + 1, 12);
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
            PlayerListScreen.this.drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
        }
    }

    private final class PlayerControlScreen extends Screen {
        private final Screen previous;
        private final PlayerRow player;
        private final List<ButtonWidget> intervalActions = new ArrayList<>();
        private TextFieldWidget interval;
        private final List<ButtonWidget> actions = new ArrayList<>();

        private PlayerControlScreen(Screen previous, PlayerRow player) {
            super(Text.translatable("gui.org-player-controller.control.title", player.name()));
            this.previous = previous;
            this.player = player;
        }

        private PlayerListScreen owner() {
            return PlayerListScreen.this;
        }

        @Override
        protected void init() {
            int left = this.width / 2 - 100;
            int top = this.height / 2 - 54;
            String command = "player " + this.player.name() + " ";
            List<String> keys = List.of("attack_once", "use_once", "attack", "use", "sneak", "stop");
            List<String> commands = List.of("attack once", "use once", "attack continuous", "use continuous", "sneak", "stop");
            this.actions.clear();
            for (int index = 0; index < keys.size(); index++) {
                String action = commands.get(index);
                this.actions.add(this.addDrawableChild(ButtonWidget.builder(
                        Text.translatable("gui.org-player-controller.control." + keys.get(index)),
                        button -> this.owner().sendCommand(command + action))
                        .dimensions(left + index % 2 * 102, top + 6 + index / 2 * BUTTON_ROW_STEP, 98, BUTTON_HEIGHT).build()));
            }
            this.interval = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                    left, top + 86, 98, BUTTON_HEIGHT, Text.translatable("gui.org-player-controller.control.ticks")));
            this.interval.setMaxLength(10);
            this.interval.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.control.ticks")));
            this.interval.setTextPredicate(value -> value.isEmpty()
                    || value.matches("[0-9]+") && Long.parseLong(value) <= Integer.MAX_VALUE);
            int current = this.player.control() == null ? 0 : this.player.control().attackInterval();
            this.interval.setText(Integer.toString(current >= 2 ? current : 10));
            this.intervalActions.clear();
            for (String action : List.of("attack", "use")) {
                String label = action.equals("attack") ? "interval" : "use_interval";
                int x = left + this.intervalActions.size() * 102;
                this.intervalActions.add(this.addDrawableChild(ButtonWidget.builder(
                        Text.translatable("gui.org-player-controller.control." + label),
                        button -> this.owner().sendCommand(command + action + " interval " + this.interval.getText()))
                        .dimensions(x, top + 66, 98, BUTTON_HEIGHT).build()));
            }
            this.interval.setChangedListener(value -> this.updateButtons());
            this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                    .dimensions(left + 102, top + 86, 98, BUTTON_HEIGHT).build());
            this.updateButtons();
        }

        private void updateButtons() {
            boolean online = this.owner().allPlayers.stream().anyMatch(row ->
                    row.name().equalsIgnoreCase(this.player.name()) && row.online() && row.fake());
            var connection = this.client.getNetworkHandler();
            boolean allowed = connection != null && connection.getCommandDispatcher().getRoot().getChild("player") != null;
            this.actions.forEach(button -> button.active = online && allowed);
            String value = this.interval.getText();
            boolean validInterval = !value.isEmpty() && Integer.parseInt(value) >= 1;
            this.intervalActions.forEach(button -> button.active = online && allowed && validInterval);
        }

        @Override
        public void tick() {
            this.owner().tick();
        }

        @Override
        public boolean shouldPause() {
            return false;
        }

        @Override
        public void close() {
            this.client.setScreen(this.previous);
            this.owner().refreshPlayers();
        }

        @Override
        public void render(DrawContext context, int mouseX, int mouseY, float delta) {
            int left = this.width / 2 - 100;
            int top = this.height / 2 - 54;
            context.fill(0, 0, this.width, this.height, 0x44000000);
            drawWindow(context, this.textRenderer, this.title, left - PANEL_PADDING, top, left + 200 + PANEL_PADDING, top + 86 + BUTTON_HEIGHT + PANEL_PADDING);
            drawInset(context, left - PANEL_PADDING, top, left + 200 + PANEL_PADDING, top + 86 + BUTTON_HEIGHT + PANEL_PADDING);
            super.render(context, mouseX, mouseY, delta);
            this.owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
        }
    }

    private final class ModifyScreen extends Screen {
        // The frame spans from 17 pixels above the body top to 99 pixels below it.
        private static final int BODY_TOP_TO_CENTER = 41;
        private final Screen previous;
        private final String name;
        private PlayerRow player;
        private final List<ButtonWidget> apply = new ArrayList<>();
        private final List<ButtonWidget> clear = new ArrayList<>();
        private final List<TextFieldWidget> delays = new ArrayList<>();

        private ModifyScreen(Screen previous, PlayerRow player) {
            super(Text.translatable("gui.org-player-controller.modify_title", player.name()));
            this.previous = previous;
            this.name = player.name();
            this.player = player;
        }

        private PlayerListScreen owner() {
            return PlayerListScreen.this;
        }

        @Override
        protected void init() {
            int left = this.width / 2 - 130;
            int top = this.height / 2 - BODY_TOP_TO_CENTER;
            String nameArgument = StringArgumentType.escapeIfRequired(this.name);
            this.apply.clear();
            this.clear.clear();
            this.delays.clear();
            for (FakePlayerStartupAction action : FakePlayerStartupAction.values()) {
                int index = this.delays.size();
                int y = top + PANEL_PADDING + index * BUTTON_ROW_STEP;
                String command = "playerManager modify startup " + nameArgument + " " + action;
                TextFieldWidget delay = this.addDrawableChild(new TextFieldWidget(this.textRenderer,
                        left + 92, y, 54, BUTTON_HEIGHT, Text.translatable("gui.org-player-controller.startup_delay")));
                delay.setMaxLength(10);
                delay.setTextPredicate(value -> value.isEmpty()
                        || (value.matches("[0-9]+") && Long.parseLong(value) <= Integer.MAX_VALUE));
                delay.setPlaceholder(Text.literal("ticks"));
                this.delays.add(delay);
                this.apply.add(this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.startup_set"),
                        button -> PlayerListScreen.this.sendCommand(command
                                + (delay.getText().isEmpty() ? "" : " " + delay.getText() + "t"))
                ).dimensions(left + 154, y, 48, BUTTON_HEIGHT).build()));
                this.clear.add(this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.org-player-controller.startup_clear"),
                        button -> PlayerListScreen.this.sendCommand(command + " clear")
                ).dimensions(left + 210, y, 48, BUTTON_HEIGHT).build()));
                delay.setChangedListener(value -> this.updateButtons());
            }
            this.updateButtons();
            this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                    .dimensions(left + 87, top + PANEL_PADDING + 3 * BUTTON_ROW_STEP, 86, BUTTON_HEIGHT).build());
        }

        private void updateButtons() {
            boolean saved = this.player != null && this.player.saved();
            FakePlayerStartupAction[] actions = FakePlayerStartupAction.values();
            for (int index = 0; index < this.apply.size(); index++) {
                String value = this.delays.get(index).getText();
                this.apply.get(index).active = saved && (value.isEmpty() || Integer.parseInt(value) > 0);
                this.clear.get(index).active = saved && this.player.startup().containsKey(actions[index].toString());
            }
        }

        private void updatePlayer(List<PlayerRow> snapshot) {
            this.player = snapshot.stream().filter(row -> row.name().equalsIgnoreCase(this.name)).findFirst().orElse(null);
            this.updateButtons();
        }

        @Override
        public void tick() {
            PlayerListScreen.this.tick();
        }

        @Override
        public boolean shouldPause() {
            return false;
        }

        @Override
        public void close() {
            this.client.setScreen(this.previous);
            PlayerListScreen.this.refreshPlayers();
        }

        @Override
        public void render(DrawContext context, int mouseX, int mouseY, float delta) {
            int left = this.width / 2 - 130;
            int top = this.height / 2 - BODY_TOP_TO_CENTER;
            context.fill(0, 0, this.width, this.height, 0x44000000);
            drawWindow(context, this.textRenderer, this.title, left - PANEL_PADDING, top, left + 258 + PANEL_PADDING,
                    top + 2 * PANEL_PADDING + 3 * BUTTON_ROW_STEP + BUTTON_HEIGHT);
            drawInset(context, left - PANEL_PADDING, top, left + 258 + PANEL_PADDING,
                    top + 2 * PANEL_PADDING + 3 * BUTTON_ROW_STEP + BUTTON_HEIGHT);
            FakePlayerStartupAction[] actions = FakePlayerStartupAction.values();
            for (int index = 0; index < actions.length; index++) {
                String action = actions[index].toString();
                Integer delay = this.player == null ? null : this.player.startup().get(action);
                Text label = Text.translatable("gui.org-player-controller.startup." + action)
                        .append(delay == null ? "  -" : "  " + delay + "t");
                context.drawText(this.textRenderer, label, left, top + PANEL_PADDING + 4 + index * BUTTON_ROW_STEP, 0xFFDDDDDD, false);
            }
            super.render(context, mouseX, mouseY, delta);
            PlayerListScreen.this.drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
        }
    }

    private final class ScheduleScreen extends Screen {
        private final Screen previous;
        private final String name;
        private PlayerRow player;
        private TextFieldWidget delay;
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
        private int pendingScheduleRequest;
        private int scheduleRequestTimeout;
        private int scheduleRefreshTicks;

        private ScheduleScreen(Screen previous, PlayerRow player) {
            super(player == null ? Text.translatable("gui.org-player-controller.schedule.global_title")
                    : Text.translatable("gui.org-player-controller.schedule.title", player.name()));
            this.previous = previous;
            this.name = player == null ? null : player.name();
            this.player = player;
        }

        private PlayerListScreen owner() {
            return PlayerListScreen.this;
        }

        private int windowTop() {
            return this.height / 2 - (this.name == null ? 70 : 82);
        }

        private int listTop() {
            return this.windowTop() + (this.name == null ? 30 : 53);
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
                Text delayLabel = Text.translatable("gui.org-player-controller.schedule.seconds");
                String draft = this.delay == null ? "" : this.delay.getText();
                this.delay = this.addDrawableChild(new TextFieldWidget(this.textRenderer, left + 2, top + 8, 256, 16, delayLabel));
                this.delay.setMaxLength(9);
                this.delay.setTextPredicate(value -> value.matches("[0-9]*"));
                this.delay.setPlaceholder(delayLabel);
                this.delay.setText(draft);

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
                this.owner().refreshPlayers();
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
                ButtonWidget cancelSelected = this.addDrawableChild(ButtonWidget.builder(
                        Text.translatable("gui.org-player-controller.schedule.cancel_selected"), button -> this.cancel(this.name))
                        .dimensions(left + 75, listTop + 96, 96, BUTTON_HEIGHT).build());
                cancelSelected.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.schedule.cancel_player")));
            }
            this.addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), button -> this.close())
                    .dimensions(left + 176, listTop + 96, 82, BUTTON_HEIGHT).build());
            this.updateScheduleButtons();
            this.refreshSchedules();
        }

        private void submit(String action) {
            String amount = action.equals("relogin") ? Integer.toString(Integer.parseInt(this.delay.getText()) * 20)
                    : this.delay.getText() + " s";
            this.owner().sendCommand("playerManager schedule " + action + " " + quote(this.name)
                    + " " + amount);
            this.scheduleRefreshTicks = 0;
        }

        private void cancel(String playerName) {
            this.owner().sendCommand("playerManager schedule cancel " + quote(playerName));
            this.scheduleRefreshTicks = 0;
        }

        private void refreshSchedules() {
            if (!ClientPlayNetworking.canSend(PlayerListNetwork.ScheduleRequest.ID)) {
                this.scheduleStatus = "unsupported";
                return;
            }
            this.pendingScheduleRequest = ++nextRequest;
            this.scheduleRequestTimeout = 100;
            this.scheduleRefreshTicks = 20;
            ClientPlayNetworking.send(new PlayerListNetwork.ScheduleRequest(this.pendingScheduleRequest));
        }

        private void updateSchedules(PlayerListNetwork.ScheduleResponse response) {
            this.scheduleRequestTimeout = 0;
            this.scheduleStatus = response.status();
            this.canCancel = response.canCancel();
            this.allSchedules = "ok".equals(this.scheduleStatus) ? response.rows() : List.of();
            this.filterSchedules();
        }

        private void filterSchedules() {
            String query = this.query.strip().toLowerCase(Locale.ROOT);
            this.schedules = this.name != null ? this.allSchedules : this.allSchedules.stream()
                    .filter(row -> row.name().toLowerCase(Locale.ROOT).contains(query))
                    .sorted(Comparator.comparingLong(ScheduleRow::remainingTicks)).toList();
            this.updateScheduleButtons();
        }

        private int pageCount() {
            return Math.max(1, Math.ceilDiv(this.schedules.size(), VISIBLE_ROWS));
        }

        private void updateScheduleButtons() {
            this.page = Math.min(this.page, this.pageCount() - 1);
            this.previousPage.active = this.page > 0;
            this.nextPage.active = this.page + 1 < this.pageCount();
            for (int row = 0; row < this.cancelButtons.size(); row++) {
                ButtonWidget button = this.cancelButtons.get(row);
                button.visible = this.page * VISIBLE_ROWS + row < this.schedules.size();
                button.active = button.visible && this.canCancel;
            }
        }

        private void updateButtons() {
            String value = this.delay.getText();
            int seconds = value.isEmpty() ? 0 : Integer.parseInt(value);
            boolean valid = seconds > 0 && seconds <= Integer.MAX_VALUE / 20;
            boolean onlineFake = this.player != null && this.player.online() && this.player.fake();
            this.login.active = valid && this.player != null && this.player.saved() && !this.player.online();
            this.logout.active = valid && onlineFake;
            boolean canRelogin = this.owner().canUseCommand("playerManager", "schedule", "relogin");
            this.relogin.active = valid && onlineFake && canRelogin;
            String hint = !canRelogin ? "relogin_denied" : !onlineFake ? "relogin_offline" : "relogin_rule";
            this.relogin.setTooltip(Tooltip.of(Text.translatable("gui.org-player-controller.schedule." + hint)));
        }

        private void updatePlayer(List<PlayerRow> snapshot) {
            if (this.name != null) {
                this.player = snapshot.stream().filter(row -> row.name().equalsIgnoreCase(this.name)).findFirst().orElse(null);
                this.updateButtons();
            }
        }

        @Override
        public void tick() {
            this.owner().tick();
            if (this.name != null && this.owner().requestTimeout == 0
                    && this.client.world != null && this.client.world.getTime() % 20 == 0) {
                this.owner().refreshPlayers();
            }
            if (this.scheduleRequestTimeout > 0 && --this.scheduleRequestTimeout == 0) {
                this.scheduleStatus = "error";
                this.allSchedules = List.of();
                this.filterSchedules();
            }
            if (this.scheduleRefreshTicks > 0) {
                this.scheduleRefreshTicks--;
            }
            if (this.scheduleRequestTimeout == 0 && this.scheduleRefreshTicks == 0
                    && !"unsupported".equals(this.scheduleStatus)) {
                this.refreshSchedules();
            }
        }

        @Override
        public boolean shouldPause() {
            return false;
        }

        @Override
        public void close() {
            this.client.setScreen(this.previous);
            this.owner().refreshPlayers();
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
                        left + 90, listTop + 6, 0xFFDDDDDD, false);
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
                context.drawText(this.textRenderer, this.textRenderer.trimToWidth(row.name(), 82),
                        left + 5, y + 4, 0xFFFFFFFF, true);
                context.drawText(this.textRenderer, Text.translatable("gui.org-player-controller.schedule.type." + row.action()),
                        left + 90, y + 4, 0xFFDDDDDD, true);
                Text remaining = Text.translatable("gui.org-player-controller.schedule.remaining",
                        Math.ceilDiv(Math.max(0, row.remainingTicks()), 20));
                context.drawText(this.textRenderer, remaining,
                        left + 184 - this.textRenderer.getWidth(remaining), y + 4, 0xFFDDDDDD, true);
            }
            context.drawCenteredTextWithShadow(this.textRenderer, (this.page + 1) + "/" + this.pageCount(),
                    left + 36, listTop + 100, 0xFFDDDDDD);
            super.render(context, mouseX, mouseY, delta);
            this.owner().drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
        }
    }

    private final class GroupPickerScreen extends Screen {
        private final Screen previous;
        private final String playerName;
        private List<String> currentGroups;
        private List<String> groups;
        private boolean hasRecord = true;
        private int page;
        private TextFieldWidget newGroup;

        private GroupPickerScreen(Screen previous, PlayerRow player) {
            super(Text.translatable("gui.org-player-controller.group_picker_title", player.name()));
            this.previous = previous;
            this.playerName = player.name();
            this.currentGroups = player.groups();
            this.groups = this.groupNames(this.owner().allPlayers);
        }

        private PlayerListScreen owner() {
            return PlayerListScreen.this;
        }

        private List<String> groupNames(List<PlayerRow> players) {
            return players.stream().flatMap(player -> player.groups().stream()).distinct().sorted().toList();
        }

        private void updateGroups(List<PlayerRow> snapshot) {
            PlayerRow player = snapshot.stream().filter(row -> row.name().equalsIgnoreCase(this.playerName))
                    .filter(PlayerRow::saved).findFirst().orElse(null);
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
                        Text.literal(this.textRenderer.trimToWidth(group, 246)), button -> this.setGroup(group))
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
        public void tick() {
            this.owner().tick();
        }

        @Override
        public boolean shouldPause() {
            return false;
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

    private final class PlayerDetailsScreen extends Screen {
        private static final int HEADER_EXTRA_HEIGHT = 7;
        private PlayerRow player;
        private final String nameArgument;
        private boolean playerMissing;

        private PlayerDetailsScreen(PlayerRow player) {
            super(Text.literal(player.name()));
            this.player = player;
            this.nameArgument = StringArgumentType.escapeIfRequired(player.name());
        }

        private PlayerListScreen owner() {
            return PlayerListScreen.this;
        }

        @Override
        protected void init() {
            this.buildControls(this::addDrawableChild, this.textRenderer,
                    this.width / 2 - 130, this.height / 2 - 96);
        }

        private void buildControls(Consumer<ClickableWidget> addWidget,
                                   TextRenderer renderer, int left, int top) {
            top += HEADER_EXTRA_HEIGHT;
            if (this.playerMissing) {
                this.addBackButton(addWidget, left, top);
                return;
            }
            ButtonWidget session = ButtonWidget.builder(Text.translatable(this.player.online()
                    ? "gui.org-player-controller.disconnect" : "gui.org-player-controller.spawn"), button ->
                    PlayerListScreen.this.sendCommand(this.player.online() ? "player " + this.nameArgument + " kill"
                            : "playerManager spawn " + this.nameArgument)
            ).dimensions(left + 2, top + 40, 80, BUTTON_HEIGHT).build();
            addWidget.accept(session);
            session.active = !this.player.online() || this.player.fake();
            addWidget.accept(ButtonWidget.builder(Text.translatable(this.player.saved()
                    ? "gui.org-player-controller.remove" : "gui.org-player-controller.save"), button -> {
                if (this.player.saved()) {
                    PlayerListScreen.this.confirmRemove(this, this.player);
                } else {
                    PlayerListScreen.this.sendCommand("playerManager save " + this.nameArgument);
                }
            }).dimensions(left + 178, top + 40, 80, BUTTON_HEIGHT).build());
            addWidget.accept(ButtonWidget.builder(Text.translatable("gui.org-player-controller.schedule.open"),
                    button -> {
                        var client = PlayerListScreen.this.client;
                        client.setScreen(new ScheduleScreen(client.currentScreen, this.player));
                    }).dimensions(left + 90, top + 40, 80, BUTTON_HEIGHT).build());
            ButtonWidget control = ButtonWidget.builder(Text.translatable("gui.org-player-controller.control.open"),
                    button -> {
                        var client = PlayerListScreen.this.client;
                        client.setScreen(new PlayerControlScreen(client.currentScreen, this.player));
                    }).dimensions(left + 2, top + (this.player.saved() ? 80 : 60), 80, BUTTON_HEIGHT).build();
            control.active = this.player.online() && this.player.fake();
            addWidget.accept(control);

            if (!this.player.saved()) {
                this.addBackButton(addWidget, left, top);
                return;
            }
            Text autoLoginLabel = Text.translatable(this.player.autoLogin()
                    ? "gui.org-player-controller.autologin.on" : "gui.org-player-controller.autologin.off");
            addWidget.accept(ButtonWidget.builder(autoLoginLabel, button ->
                    PlayerListScreen.this.sendCommand("playerManager autologin " + this.nameArgument
                            + " " + !this.player.autoLogin())
            ).dimensions(left + 90, top + 60, 80, BUTTON_HEIGHT).build());

            ButtonWidget modify = ButtonWidget.builder(Text.translatable("gui.org-player-controller.modify"),
                    button -> {
                        var client = PlayerListScreen.this.client;
                        client.setScreen(new ModifyScreen(client.currentScreen, this.player));
                    }).dimensions(left + 178, top + 60, 80, BUTTON_HEIGHT).build();
            var connection = PlayerListScreen.this.client.getNetworkHandler();
            var manager = connection == null ? null : connection.getCommandDispatcher().getRoot().getChild("playerManager");
            var modifyCommand = manager == null ? null : manager.getChild("modify");
            modify.active = modifyCommand != null && modifyCommand.getChild("startup") != null;
            addWidget.accept(modify);

            ButtonWidget updateRecord = ButtonWidget.builder(Text.translatable("gui.org-player-controller.resave"),
                    button -> PlayerListScreen.this.sendCommand("playerManager modify resave " + this.nameArgument)
            ).dimensions(left + 2, top + 60, 80, BUTTON_HEIGHT).build();
            updateRecord.active = this.player.online() && this.player.fake();
            addWidget.accept(updateRecord);

            Text commentLabel = Text.translatable("gui.org-player-controller.comment");
            TextFieldWidget comment = new TextFieldWidget(renderer,
                    left + 2, top + 100, 124, 16, commentLabel);
            addWidget.accept(comment);
            comment.setMaxLength(Math.max(PacketByteBuf.DEFAULT_MAX_STRING_LENGTH, this.player.comment().length()));
            comment.setPlaceholder(commentLabel.copy().withColor(0xAAAAAA));
            ButtonWidget saveComment = ButtonWidget.builder(Text.translatable("gui.org-player-controller.save_comment"),
                    button -> PlayerListScreen.this.sendCommand(this.commentCommand(comment.getText())))
                    .dimensions(left + 134, top + 100, 124, BUTTON_HEIGHT).build();
            addWidget.accept(saveComment);
            comment.setChangedListener(value -> {
                saveComment.active = this.commentCommand(value).length() <= PacketByteBuf.DEFAULT_MAX_STRING_LENGTH;
                saveComment.setTooltip(saveComment.active ? null : Tooltip.of(Text.translatable("gui.org-player-controller.comment_too_long")));
            });
            comment.setText(this.player.comment());

            ButtonWidget changeGroup = ButtonWidget.builder(Text.translatable("gui.org-player-controller.group_picker"), button -> {
                var client = this.owner().client;
                client.setScreen(new GroupPickerScreen(client.currentScreen, this.player));
                this.owner().refreshPlayers();
            }).dimensions(left + 134, top + 120, 124, BUTTON_HEIGHT).build();
            changeGroup.active = this.owner().canUseCommand("opcGroup", "set") || this.owner().canUseCommand("opcGroup", "clear");
            addWidget.accept(changeGroup);

            this.addBackButton(addWidget, left, top);
        }

        private String commentCommand(String value) {
            return "playerManager modify comment " + this.nameArgument + (value.isEmpty() ? "" : " " + quote(value));
        }

        private void addBackButton(Consumer<ClickableWidget> addWidget,
                                   int left, int top) {
            if (PlayerListScreen.this.selectedDetails == this && PlayerListScreen.this.isSplit()) {
                return;
            }
            addWidget.accept(ButtonWidget.builder(Text.translatable("gui.back"),
                    button -> this.close()).dimensions(left + 134, top + (this.player.saved() && !this.playerMissing ? 140 : 60), 124, BUTTON_HEIGHT).build());
        }

        private void updatePlayer(List<PlayerRow> snapshot) {
            PlayerRow updated = snapshot.stream()
                    .filter(row -> row.name().equalsIgnoreCase(this.player.name()))
                    .findFirst().orElse(null);
            if (updated == null) {
                if (!this.playerMissing) {
                    this.playerMissing = true;
                    this.rebuildControls();
                }
            } else if (!this.playerMissing && updated.withoutLocation().equals(this.player.withoutLocation())) {
                this.player = updated;
            } else {
                this.playerMissing = false;
                this.player = updated;
                this.rebuildControls();
            }
        }

        private void rebuildControls() {
            if (PlayerListScreen.this.client.currentScreen == PlayerListScreen.this
                    && PlayerListScreen.this.selectedDetails == this) {
                PlayerListScreen.this.clearAndInit();
            } else {
                this.clearAndInit();
            }
        }

        @Override
        public void tick() {
            PlayerListScreen.this.tick();
        }

        @Override
        public boolean shouldPause() {
            return false;
        }

        @Override
        public void close() {
            this.client.setScreen(PlayerListScreen.this);
        }

        @Override
        public void render(DrawContext context, int mouseX, int mouseY, float delta) {
            int left = this.width / 2 - 130;
            int top = this.height / 2 - 96;
            context.fill(0, 0, this.width, this.height, 0x44000000);
            this.drawDetails(context, this.textRenderer, left, top, false);
            super.render(context, mouseX, mouseY, delta);
            PlayerListScreen.this.drawOperationMessages(context, this.textRenderer, this.width, this.height - 3);
        }

        private int panelHeight() {
            if (this.playerMissing || !this.player.saved()) {
                return HEADER_EXTRA_HEIGHT + 60 + BUTTON_HEIGHT + PANEL_PADDING;
            }
            return HEADER_EXTRA_HEIGHT + 140 + BUTTON_HEIGHT + PANEL_PADDING;
        }

        private void drawDetails(DrawContext context, TextRenderer renderer,
                                 int left, int top, boolean split) {
            if (!split) {
                drawWindow(context, renderer, this.title, left + 2 - PANEL_PADDING, top, left + 258 + PANEL_PADDING, top + this.panelHeight());
                drawInset(context, left + 2 - PANEL_PADDING, top, left + 258 + PANEL_PADDING, top + this.panelHeight());
            }
            context.fill(left, top + 3, left + 260, top + 36 + HEADER_EXTRA_HEIGHT, 0xFF424246);
            PlayerListScreen.this.drawHead(context, this.player, left + 3, top + 7, 24);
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
            Text status = this.playerMissing ? Text.translatable("gui.org-player-controller.player_missing")
                    : filterLabel(this.player.online() ? Filter.ONLINE : Filter.OFFLINE);
            int statusWidth = renderer.getWidth(status) + 6;
            String name = renderer.trimToWidth(this.title.getString(), Math.max(0, titleWidth - statusWidth));
            context.drawText(renderer, name, left + 34, top + 8, 0xFFFFFFFF, true);
            int statusOffset = renderer.getWidth(name) + 6;
            context.drawText(renderer, renderer.trimToWidth(status.getString(), Math.max(0, titleWidth - statusOffset)),
                    left + 34 + statusOffset, top + 8,
                    !this.playerMissing && this.player.online() ? 0xFF77E354 : 0xFFDDDDDD, true);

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
            if (showControl) {
                List<String> labels = new ArrayList<>();
                if (control.attackInterval() > 0) {
                    labels.add(Text.translatable(control.attackInterval() == 1
                            ? "gui.org-player-controller.control.attack"
                            : "gui.org-player-controller.control.attack_ticks", control.attackInterval()).getString());
                }
                if (control.useInterval() > 0) {
                    labels.add(Text.translatable(control.useInterval() == 1
                            ? "gui.org-player-controller.control.use"
                            : "gui.org-player-controller.control.use_ticks", control.useInterval()).getString());
                }
                if (control.sneaking()) {
                    labels.add(Text.translatable("gui.org-player-controller.control.sneak").getString());
                }
                String action = labels.isEmpty() ? Text.translatable("gui.org-player-controller.control.idle").getString()
                        : String.join(" · ", labels);
                context.drawText(renderer, renderer.trimToWidth(action, left + 257 - x),
                        x, top + 32, 0xFFDDDDDD, false);
            }
            if (this.player.saved() && !this.playerMissing) {
                Text groupLabel = this.player.groups().isEmpty()
                        ? Text.translatable("gui.org-player-controller.no_groups")
                        : Text.translatable("gui.org-player-controller.groups", String.join(", ", this.player.groups()));
                context.drawText(renderer, renderer.trimToWidth(groupLabel.getString(), 124),
                        left + 2, top + 124 + HEADER_EXTRA_HEIGHT, 0xFFDDDDDD, true);
            }
        }
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

}
