package com.ixce.orgplayercontroller;

import net.minecraft.util.math.Direction;
import carpet.fakes.ServerPlayerInterface;
import carpet.helpers.EntityPlayerActionPack.Action;
import carpet.helpers.EntityPlayerActionPack.ActionType;
import carpet.patches.EntityPlayerMPFake;
import com.ixce.orgplayercontroller.mixin.ActionPackAccessor;
import com.ixce.orgplayercontroller.mixin.ActionAccessor;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.ixce.orgplayercontroller.mixin.DelayedScheduleAccessor;
import com.ixce.orgplayercontroller.mixin.ReloginScheduleAccessor;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.CommandManager;
import net.minecraft.text.Text;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import org.carpetorgaddition.periodic.ServerComponentCoordinator;
import org.carpetorgaddition.periodic.fakeplayer.FakePlayerSerializer;
import org.carpetorgaddition.periodic.task.schedule.DelayedLoginTask;
import org.carpetorgaddition.periodic.task.schedule.DelayedLogoutTask;
import org.carpetorgaddition.periodic.task.schedule.PlayerScheduleTask;
import org.carpetorgaddition.periodic.task.schedule.ReLoginTask;
import org.carpetorgaddition.util.FetcherUtils;

public final class PlayerListNetwork {
    private static final Gson GSON = new Gson();
    private static final TypeToken<List<PlayerRow>> ROWS = new TypeToken<>() {};
    private static final TypeToken<List<ScheduleRow>> SCHEDULES = new TypeToken<>() {};
    private static final int MAX_JSON_LENGTH = JsonParts.LIMIT;

    private record Roster(String json, String fingerprint) {
        Roster(String json) { this(json, JsonParts.fingerprint(json)); }
    }

    // Shared only for the current tick. Permissions are checked on every request.
    private static final Map<MinecraftServer, Roster> ROSTERS = new java.util.concurrent.ConcurrentHashMap<>();

    private PlayerListNetwork() {
    }

    public record Request(int sequence) implements CustomPayload {
        public static final Id<Request> ID = new Id<>(Identifier.of(OrgPlayerController.MOD_ID, "list_request"));
        public static final PacketCodec<RegistryByteBuf, Request> CODEC =
                PacketCodec.tuple(PacketCodecs.VAR_INT, Request::sequence, Request::new);

        @Override
        public Id<Request> getId() {
            return ID;
        }
    }

    public record Response(int sequence, String status, String json) implements CustomPayload {
        public static final Id<Response> ID = new Id<>(Identifier.of(OrgPlayerController.MOD_ID, "list_response"));
        public static final PacketCodec<RegistryByteBuf, Response> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Response::sequence,
                PacketCodecs.string(32), Response::status,
                PacketCodecs.string(MAX_JSON_LENGTH), Response::json, Response::new);

        @Override
        public Id<Response> getId() {
            return ID;
        }

        public List<PlayerRow> rows() {
            return decodeRows(this.json);
        }

        public static List<PlayerRow> decodeRows(String json) {
            return GSON.fromJson(json, ROWS);
        }

        static void sendRows(int sequence, List<PlayerRow> rows, Consumer<Response> send) {
            String json = GSON.toJson(rows, ROWS.getType());
            JsonParts.send(json, (status, data) -> send.accept(new Response(sequence, status, data)));
        }
    }

    /** Separate channel keeps legacy clients and servers wire-compatible. */
    public record Query(int sequence, String kind, String target) implements CustomPayload {
        public static final Id<Query> ID = new Id<>(Identifier.of(OrgPlayerController.MOD_ID, "query_v2"));
        public static final PacketCodec<RegistryByteBuf, Query> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, Query::sequence, PacketCodecs.string(16), Query::kind,
                PacketCodecs.string(256), Query::target, Query::new);

        @Override
        public Id<Query> getId() {
            return ID;
        }
    }

    public record ScheduleRequest(int sequence) implements CustomPayload {
        public static final Id<ScheduleRequest> ID = new Id<>(Identifier.of(OrgPlayerController.MOD_ID, "schedule_request"));
        public static final PacketCodec<RegistryByteBuf, ScheduleRequest> CODEC =
                PacketCodec.tuple(PacketCodecs.VAR_INT, ScheduleRequest::sequence, ScheduleRequest::new);

        @Override
        public Id<ScheduleRequest> getId() {
            return ID;
        }
    }

    public record ScheduleResponse(int sequence, String status, boolean canCancel, String json) implements CustomPayload {
        public static final Id<ScheduleResponse> ID = new Id<>(Identifier.of(OrgPlayerController.MOD_ID, "schedule_response"));
        public static final PacketCodec<RegistryByteBuf, ScheduleResponse> CODEC = PacketCodec.tuple(
                PacketCodecs.VAR_INT, ScheduleResponse::sequence,
                PacketCodecs.string(32), ScheduleResponse::status,
                PacketCodecs.BOOLEAN, ScheduleResponse::canCancel,
                PacketCodecs.string(MAX_JSON_LENGTH), ScheduleResponse::json, ScheduleResponse::new);

        @Override
        public Id<ScheduleResponse> getId() {
            return ID;
        }

        public List<ScheduleRow> rows() {
            return GSON.fromJson(this.json, SCHEDULES);
        }
    }

    public record ScheduleRow(String name, String action, long remainingTicks) {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            CommandNode<ServerCommandSource> root = dispatcher.getRoot();
            var toggle = CommandManager.literal("opcToggle")
                    .requires(source -> canUse(root, source, "playerManager", "list")
                            && canUse(root, source, "player", "player", "stop"));
            for (var entry : TOGGLES.entrySet()) {
                String key = entry.getKey();
                String[] path = ("player player " + entry.getValue()).split(" ");
                var target = CommandManager.argument("name", StringArgumentType.string())
                        .executes(ctx -> toggleAction(ctx.getSource(), StringArgumentType.getString(ctx, "name"), key, 0));
                if (entry.getValue().endsWith(" interval")) {
                    target.then(CommandManager.argument("ticks", IntegerArgumentType.integer(1))
                            .executes(ctx -> toggleAction(ctx.getSource(), StringArgumentType.getString(ctx, "name"),
                                    key, IntegerArgumentType.getInteger(ctx, "ticks"))));
                }
                toggle.then(CommandManager.literal(key).requires(source -> canUse(root, source, path)
                        && (!key.equals("sneak") || canUse(root, source, "player", "player", "unsneak"))).then(target));
            }
            dispatcher.register(toggle);
            var once = CommandManager.literal("opcAction")
                    .requires(source -> canUse(root, source, "playerManager", "list"));
            SINGLE_ACTIONS.forEach((key, command) -> {
                String[] path = ("player player " + command).split(" ");
                once.then(CommandManager.literal(key).requires(source -> canUse(root, source, path))
                        .then(CommandManager.argument("name", StringArgumentType.string())
                                .executes(ctx -> singleAction(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "name"), key))));
            });
            dispatcher.register(once);
            dispatcher.register(CommandManager.literal("opcRenameGroup")
                    .requires(source -> canUse(root, source, "playerManager", "group", "add")
                            && canUse(root, source, "playerManager", "group", "remove"))
                    .then(CommandManager.argument("old", StringArgumentType.string())
                            .then(CommandManager.argument("name", StringArgumentType.string())
                                    .executes(context -> renameGroup(context.getSource(),
                                            StringArgumentType.getString(context, "old"),
                                            StringArgumentType.getString(context, "name"))))));
            var group = CommandManager.literal("opcGroup")
                    .requires(source -> canUse(root, source, "playerManager", "list"));
            for (String action : List.of("spawn", "disconnect")) {
                boolean disconnect = action.equals("disconnect");
                group.then(CommandManager.literal(action)
                        .requires(source -> disconnect ? canUse(root, source, "player", "player", "kill")
                                : canUse(root, source, "playerManager", "spawn"))
                        .then(CommandManager.argument("group", StringArgumentType.string())
                                .executes(context -> runGroup(context.getSource(),
                                        StringArgumentType.getString(context, "group"), disconnect))));
            }
            group.then(CommandManager.literal("set")
                    .requires(source -> canUse(root, source, "playerManager", "group", "add"))
                    .then(CommandManager.argument("player", StringArgumentType.string())
                            .then(CommandManager.argument("group", StringArgumentType.string())
                                    .executes(context -> changeGroup(root, context.getSource(),
                                            StringArgumentType.getString(context, "player"),
                                            StringArgumentType.getString(context, "group"))))));
            group.then(CommandManager.literal("clear")
                    .requires(source -> canUse(root, source, "playerManager", "group", "remove"))
                    .then(CommandManager.argument("player", StringArgumentType.string())
                            .executes(context -> changeGroup(root, context.getSource(),
                                    StringArgumentType.getString(context, "player"), null))));
            dispatcher.register(group);
        });
        PayloadTypeRegistry.playC2S().register(Request.ID, Request.CODEC);
        PayloadTypeRegistry.playS2C().register(Response.ID, Response.CODEC);
        PayloadTypeRegistry.playC2S().register(ScheduleRequest.ID, ScheduleRequest.CODEC);
        PayloadTypeRegistry.playS2C().register(ScheduleResponse.ID, ScheduleResponse.CODEC);
        PayloadTypeRegistry.playC2S().register(Query.ID, Query.CODEC);
        GroupJobs.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(ROSTERS::remove);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(ROSTERS::remove);
        ServerPlayNetworking.registerGlobalReceiver(ScheduleRequest.ID, (request, context) ->
                schedules(context.player(), request.sequence(), "", false));
        ServerPlayNetworking.registerGlobalReceiver(Request.ID, (request, context) ->
                players(context.player(), request.sequence(), null, true));
        ServerPlayNetworking.registerGlobalReceiver(Query.ID, (request, context) -> {
            switch (request.kind()) {
                case "list" -> players(context.player(), request.sequence(), request.target(), false);
                case "detail" -> players(context.player(), request.sequence(), request.target(), true);
                case "schedule" -> schedules(context.player(), request.sequence(), request.target(), true);
            }
        });
    }

    private static void players(ServerPlayerEntity player, int sequence, String target, boolean details) {
        if (!ServerPlayNetworking.canSend(player, Response.ID)) return;
        var source = player.getCommandSource();
        MinecraftServer server = source.getServer();
        var root = server.getCommandManager().getDispatcher().getRoot();
        if (!canUse(root, source, "playerManager", "list")) {
            ServerPlayNetworking.send(player, new Response(sequence, "denied", ""));
            return;
        }
        try {
            if (details) {
                Response.sendRows(sequence, readPlayers(server, target, true),
                        response -> ServerPlayNetworking.send(player, response));
                return;
            }
            // The list query's formerly unused target carries the last full roster digest.
            Roster roster = ROSTERS.computeIfAbsent(server, key ->
                    new Roster(GSON.toJson(readPlayers(key, null, false), ROWS.getType())));
            if (roster.fingerprint().equals(target)) {
                ServerPlayNetworking.send(player, new Response(sequence, "unchanged", target));
            } else {
                JsonParts.send(roster.json(), (status, data) ->
                        ServerPlayNetworking.send(player, new Response(sequence, status, data)));
            }
        } catch (RuntimeException exception) {
            OrgPlayerController.LOGGER.error("Could not read player manager records", exception);
            ServerPlayNetworking.send(player, new Response(sequence, "error", ""));
        }
    }

    private static void schedules(ServerPlayerEntity player, int sequence, String target, boolean split) {
        if (!ServerPlayNetworking.canSend(player, ScheduleResponse.ID)) return;
        try {
            sendSchedules(sequence, player.getCommandSource(), target, split,
                    response -> ServerPlayNetworking.send(player, response));
        } catch (RuntimeException exception) {
            OrgPlayerController.LOGGER.error("Could not read schedules", exception);
            ServerPlayNetworking.send(player, new ScheduleResponse(sequence, "error", false, ""));
        }
    }

    private static void sendSchedules(int sequence, ServerCommandSource source, String target,
                                      boolean split, Consumer<ScheduleResponse> send) {
        MinecraftServer server = source.getServer();
        CommandNode<ServerCommandSource> root = server.getCommandManager().getDispatcher().getRoot();
        if (!canUse(root, source, "playerManager", "schedule", "list")) {
            send.accept(new ScheduleResponse(sequence, "denied", false, ""));
            return;
        }
        List<ScheduleRow> rows = ServerComponentCoordinator.getCoordinator(server).getServerTaskManager()
                .stream(PlayerScheduleTask.class)
                .filter(task -> target.isEmpty() || target.equalsIgnoreCase(task.getPlayerName()))
                .map(task -> switch (task) {
                    case DelayedLoginTask login when !login.stopped() -> new ScheduleRow(login.getPlayerName(), "login",
                            ((DelayedScheduleAccessor) login).opc$getRemainingTicks());
                    case DelayedLogoutTask logout when !logout.stopped() -> new ScheduleRow(logout.getPlayerName(), "logout",
                            ((DelayedScheduleAccessor) logout).opc$getRemainingTicks());
                    case ReLoginTask relogin when !relogin.stopped() -> new ScheduleRow(relogin.getPlayerName(), "relogin",
                            ((ReloginScheduleAccessor) relogin).opc$getRemainingTicks());
                    default -> null;
                })
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(ScheduleRow::name, String.CASE_INSENSITIVE_ORDER).thenComparing(ScheduleRow::action))
                .toList();
        String json = GSON.toJson(rows, SCHEDULES.getType());
        boolean cancel = canUse(root, source, "playerManager", "schedule", "cancel");
        if (!split && json.length() > MAX_JSON_LENGTH) {
            send.accept(new ScheduleResponse(sequence, "error", false, ""));
            return;
        }
        JsonParts.send(json, (status, data) -> send.accept(new ScheduleResponse(sequence, status, cancel, data)));
    }

    static boolean canUse(CommandNode<ServerCommandSource> node, ServerCommandSource source, String... path) {
        for (String segment : path) {
            node = node.getChild(segment);
            if (node == null || !node.canUse(source)) {
                return false;
            }
        }
        return true;
    }

    private static int renameGroup(ServerCommandSource source, String oldName, String newName) {
        List<FakePlayerSerializer> records = FetcherUtils.getFakePlayerSerializationManager(source.getServer()).list();
        List<FakePlayerSerializer> members = records.stream()
                .filter(record -> record.getGroups().contains(oldName)).toList();
        if (newName.isBlank() || !newName.equals(newName.strip()) || newName.length() > 64
                || records.stream().anyMatch(record -> record.getGroups().contains(newName))) {
            source.sendError(Text.translatable("gui.org-player-controller.rename_invalid"));
            return 0;
        }
        if (members.isEmpty()) {
            source.sendError(Text.translatable("gui.org-player-controller.rename_missing"));
            return 0;
        }
        for (FakePlayerSerializer member : members) {
            member.removeFromGroup(oldName);
            member.addToGroup(newName);
        }
        source.sendFeedback(() -> Text.translatable("gui.org-player-controller.rename_success", newName), false);
        return members.size();
    }

    private static int changeGroup(CommandNode<ServerCommandSource> root, ServerCommandSource source,
                                   String playerName, String target) {
        var manager = FetcherUtils.getFakePlayerSerializationManager(source.getServer());
        FakePlayerSerializer player = manager.get(playerName).orElse(null);
        if (player == null) {
            source.sendError(Text.translatable("gui.org-player-controller.group_record_missing", playerName));
            return 0;
        }
        if (target != null && (target.isBlank() || ((target.length() > 64 || !target.equals(target.strip()))
                && manager.list().stream().noneMatch(record -> record.getGroups().contains(target))))) {
            source.sendError(Text.translatable("gui.org-player-controller.group_name_invalid"));
            return 0;
        }
        List<String> previous = player.getGroups().stream()
                .filter(name -> name != null && !name.isBlank() && !name.equals(target)).toList();
        if (!previous.isEmpty() && !canUse(root, source, "playerManager", "group", "remove")) {
            source.sendError(Text.translatable("gui.org-player-controller.group_change_denied"));
            return 0;
        }
        if (target != null && !player.getGroups().contains(target)) {
            player.addToGroup(target);
        }
        previous.forEach(player::removeFromGroup);
        source.sendFeedback(() -> target == null
                ? Text.translatable("gui.org-player-controller.group_clear_success", player.getFakePlayerName())
                : Text.translatable("gui.org-player-controller.group_set_success", player.getFakePlayerName(), target), false);
        return 1;
    }

    private static int runGroup(ServerCommandSource source, String group, boolean disconnect) {
        MinecraftServer server = source.getServer();
        return GroupJobs.enqueue(server, source, group, disconnect);
    }

    private static List<PlayerRow> readPlayers(MinecraftServer server, String target, boolean details) {
        Map<String, PlayerRow> rows = new LinkedHashMap<>();
        var manager = FetcherUtils.getFakePlayerSerializationManager(server);
        var records = target == null ? manager.list() : manager.get(target).stream().toList();
        for (FakePlayerSerializer saved : records) {
            String name = saved.getFakePlayerName();
            JsonObject data = details ? saved.toJson() : null;
            Map<String, Integer> startup = new LinkedHashMap<>();
            if (data != null && data.has("startup")) {
                for (JsonElement element : data.getAsJsonArray("startup")) {
                    JsonObject action = element.getAsJsonObject();
                    startup.put(action.get("action").getAsString(), action.get("delay").getAsInt());
                }
            }
            ServerPlayerEntity online = server.getPlayerManager().getPlayer(name);
            rows.put(name.toLowerCase(Locale.ROOT),
                    new PlayerRow(name, online != null, true, online instanceof EntityPlayerMPFake,
                            ((com.ixce.orgplayercontroller.mixin.AutoLoginAccessor) (Object) saved).opc$isAutoLogin(),
                            saved.hasComment() ? saved.getComment() : "", saved.getGroups().stream()
                                    .filter(Objects::nonNull)
                                    .filter(group -> !group.isBlank())
                                    .sorted().toList(), Map.copyOf(startup),
                            !details ? null : online == null ? new PlayerLocation(data)
                                    : online instanceof EntityPlayerMPFake ? new PlayerLocation(online) : null,
                            details ? ControlState.read(online) : null,
                            details && online instanceof EntityPlayerMPFake ? PlayerHealth.read(online) : null));
        }
        var players = server.getPlayerManager();
        if (target != null) {
            addOnline(rows, players.getPlayer(target), details);
        } else {
            for (var online : players.getPlayerList()) addOnline(rows, online, details);
        }
        return List.copyOf(rows.values());
    }

    private static void addOnline(Map<String, PlayerRow> rows, ServerPlayerEntity online, boolean details) {
        if (!(online instanceof EntityPlayerMPFake)) return;
        String name = online.getNameForScoreboard();
        rows.computeIfAbsent(name.toLowerCase(Locale.ROOT), ignored -> new PlayerRow(
                name, true, false, true, false, "", List.of(), Map.of(),
                details ? new PlayerLocation(online) : null, details ? ControlState.read(online) : null,
                details ? PlayerHealth.read(online) : null));
    }

    public record PlayerLocation(String dimension, int x, int y, int z) {
        public PlayerLocation(ServerPlayerEntity player) {
            this(player.getWorld().getRegistryKey().getValue().toString(),
                    player.getBlockX(), player.getBlockY(), player.getBlockZ());
        }

        public PlayerLocation(JsonObject saved) {
            this(saved.get("dimension").getAsString(), coordinate(saved, "x"),
                    coordinate(saved, "y"), coordinate(saved, "z"));
        }

        private static int coordinate(JsonObject saved, String axis) {
            return (int) Math.floor(saved.getAsJsonObject("pos").get(axis).getAsDouble());
        }
    }

    private static final Map<String, String> SINGLE_ACTIONS = Map.of(
            "attack_once", "attack once", "use_once", "use once", "jump", "jump once",
            "turn_left", "turn left", "turn_right", "turn right", "turn_back", "turn back",
            "up", "look up", "down", "look down", "stop", "stop");

    private static int singleAction(ServerCommandSource source, String name, String key) {
        var player = source.getServer().getPlayerManager().getPlayer(name);
        if (!(player instanceof EntityPlayerMPFake)) return 0;
        var pack = ((ServerPlayerInterface) player).getActionPack();
        switch (key) {
            case "attack_once" -> pack.start(ActionType.ATTACK, Action.once());
            case "use_once" -> pack.start(ActionType.USE, Action.once());
            case "jump" -> pack.start(ActionType.JUMP, Action.once());
            case "turn_left" -> pack.turn(-90, 0);
            case "turn_right" -> pack.turn(90, 0);
            case "turn_back" -> pack.turn(180, 0);
            case "up" -> pack.look(Direction.UP);
            case "down" -> pack.look(Direction.DOWN);
            case "stop" -> pack.stopAll();
            default -> { return 0; }
        }
        return 1;
    }

    private static final Map<String, String> TOGGLES = Map.of(
            "attack", "attack continuous", "use", "use continuous",
            "interval", "attack interval", "use_interval", "use interval",
            "forward", "move forward", "backward", "move backward",
            "left", "move left", "right", "move right", "sneak", "sneak");

    private static int toggleAction(ServerCommandSource source, String name, String key, int ticks) {
        var player = source.getServer().getPlayerManager().getPlayer(name);
        if (!(player instanceof EntityPlayerMPFake)) return 0;
        var pack = ((ServerPlayerInterface) player).getActionPack();
        // Resolve both clicks on the server, even when the client has not received the first update yet.
        boolean stop = ControlState.read(player).running(key);
        switch (key) {
            case "forward", "backward" -> pack.setForward(stop ? 0 : key.equals("forward") ? 1 : -1);
            case "left", "right" -> pack.setStrafing(stop ? 0 : key.equals("left") ? 1 : -1);
            case "sneak" -> pack.setSneaking(!stop);
            case "attack", "use", "interval", "use_interval" -> {
                boolean periodic = key.endsWith("interval");
                if (!stop && periodic && ticks == 0) return 0;
                ActionType type = key.startsWith("use") ? ActionType.USE : ActionType.ATTACK;
                // Carpet stops only the given action when its replacement is null.
                pack.start(type, stop ? null : periodic ? Action.interval(ticks) : Action.continuous());
            }
            default -> { return 0; }
        }
        return 1;
    }

    public record ControlState(int attackInterval, int useInterval, boolean sneaking, float forward, float strafe,
                               boolean periodicAttack, boolean periodicUse) {
        public boolean running(String key) {
            return switch (key) {
                case "attack" -> attackInterval == 1 && !periodicAttack;
                case "use" -> useInterval == 1 && !periodicUse;
                case "interval" -> attackInterval > 1 || attackInterval == 1 && periodicAttack;
                case "use_interval" -> useInterval > 1 || useInterval == 1 && periodicUse;
                case "sneak" -> sneaking;
                case "forward" -> forward > 0;
                case "backward" -> forward < 0;
                case "left" -> strafe > 0;
                case "right" -> strafe < 0;
                default -> false;
            };
        }

        public ControlState(int attackInterval, int useInterval, boolean sneaking) {
            this(attackInterval, useInterval, sneaking, 0, 0, false, false);
        }

        private static ControlState read(ServerPlayerEntity player) {
            if (!(player instanceof EntityPlayerMPFake)) {
                return null;
            }
            var pack = ((ServerPlayerInterface) player).getActionPack();
            var accessor = (ActionPackAccessor) pack;
            var actions = accessor.opc$getActions();
            return new ControlState(interval(actions.get(ActionType.ATTACK)), interval(actions.get(ActionType.USE)),
                    player.isSneaking(), accessor.opc$getForward(), accessor.opc$getStrafing(),
                    periodic(actions.get(ActionType.ATTACK)), periodic(actions.get(ActionType.USE)));
        }

        private static boolean periodic(Action action) {
            return interval(action) > 0 && !((ActionAccessor) (Object) action).opc$isContinuous();
        }

        private static int interval(Action action) {
            return action == null || action.done || action.limit == 1 ? 0 : action.interval;
        }
    }

    public record PlayerHealth(float current, float maximum) {
        private static PlayerHealth read(ServerPlayerEntity player) {
            return player == null ? null : new PlayerHealth(player.getHealth(), player.getMaxHealth());
        }
    }

    public record PlayerRow(String name, boolean online, boolean saved, boolean fake, boolean autoLogin, String comment, List<String> groups, Map<String, Integer> startup, PlayerLocation location, ControlState control, PlayerHealth health) {
        public PlayerRow {
            if (online && !fake) {
                location = null;
                control = null;
                health = null;
            }
        }

        public boolean occupied() {
            return online && !fake;
        }

        public PlayerRow withoutLocation() {
            return new PlayerRow(this.name, this.online, this.saved, this.fake, this.autoLogin,
                    this.comment, this.groups, this.startup, null, null, null);
        }
    }
}
