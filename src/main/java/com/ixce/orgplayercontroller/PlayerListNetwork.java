package com.ixce.orgplayercontroller;

import net.minecraft.core.Direction;
import carpet.fakes.ServerPlayerInterface;
import carpet.helpers.EntityPlayerActionPack.Action;
import carpet.helpers.EntityPlayerActionPack.ActionType;
import carpet.patches.EntityPlayerMPFake;
import com.ixce.orgplayercontroller.mixin.ActionPackAccessor;
import com.ixce.orgplayercontroller.mixin.ActionAccessor;
import com.ixce.orgplayercontroller.mixin.DelayedScheduleAccessor;
import com.ixce.orgplayercontroller.mixin.ReloginScheduleAccessor;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.tree.CommandNode;
//? if <26.4 {
import static com.mojang.brigadier.arguments.StringArgumentType.string;
import static com.mojang.brigadier.arguments.IntegerArgumentType.integer;
//?} else {
/*import static net.minecraft.commands.arguments.StringArgument.string;
import static net.minecraft.commands.arguments.IntegerArgument.integer;
*///?}
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.Identifier;
import boat.carpetorgaddition.periodic.ServerComponentCoordinator;
import boat.carpetorgaddition.periodic.fakeplayer.FakePlayerSerializer;
import boat.carpetorgaddition.periodic.task.schedule.DelayedLoginTask;
import boat.carpetorgaddition.periodic.task.schedule.DelayedLogoutTask;
import boat.carpetorgaddition.periodic.task.schedule.PlayerScheduleTask;
import boat.carpetorgaddition.periodic.task.schedule.ReLoginTask;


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

    public record Request(int sequence) implements CustomPacketPayload {
        public static final Type<Request> ID = new Type<>(Identifier.fromNamespaceAndPath(OrgPlayerController.MOD_ID, "list_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Request::sequence, Request::new);

        @Override
        public Type<Request> type() {
            return ID;
        }
    }

    public record Response(int sequence, String status, String json) implements CustomPacketPayload {
        public static final Type<Response> ID = new Type<>(Identifier.fromNamespaceAndPath(OrgPlayerController.MOD_ID, "list_response"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Response> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Response::sequence,
                ByteBufCodecs.stringUtf8(32), Response::status,
                ByteBufCodecs.stringUtf8(MAX_JSON_LENGTH), Response::json, Response::new);

        @Override
        public Type<Response> type() {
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
    public record Query(int sequence, String kind, String target) implements CustomPacketPayload {
        public static final Type<Query> ID = new Type<>(Identifier.fromNamespaceAndPath(OrgPlayerController.MOD_ID, "query_v2"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Query> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Query::sequence, ByteBufCodecs.stringUtf8(16), Query::kind,
                ByteBufCodecs.stringUtf8(256), Query::target, Query::new);

        @Override
        public Type<Query> type() {
            return ID;
        }
    }

    public record ScheduleRequest(int sequence) implements CustomPacketPayload {
        public static final Type<ScheduleRequest> ID = new Type<>(Identifier.fromNamespaceAndPath(OrgPlayerController.MOD_ID, "schedule_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ScheduleRequest> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, ScheduleRequest::sequence, ScheduleRequest::new);

        @Override
        public Type<ScheduleRequest> type() {
            return ID;
        }
    }

    public record ScheduleResponse(int sequence, String status, boolean canCancel, String json) implements CustomPacketPayload {
        public static final Type<ScheduleResponse> ID = new Type<>(Identifier.fromNamespaceAndPath(OrgPlayerController.MOD_ID, "schedule_response"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ScheduleResponse> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ScheduleResponse::sequence,
                ByteBufCodecs.stringUtf8(32), ScheduleResponse::status,
                ByteBufCodecs.BOOL, ScheduleResponse::canCancel,
                ByteBufCodecs.stringUtf8(MAX_JSON_LENGTH), ScheduleResponse::json, ScheduleResponse::new);

        @Override
        public Type<ScheduleResponse> type() {
            return ID;
        }

        public List<ScheduleRow> rows() {
            return GSON.fromJson(this.json, SCHEDULES);
        }
    }

    public record ScheduleRow(String name, String action, long remainingTicks) {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> {
            CommandNode<CommandSourceStack> root = dispatcher.getRoot();
            var toggle = Commands.literal("opcToggle")
                    .requires(requirement(source -> canUse(root, source, "playerManager", "list")
                            && canUse(root, source, "player", "player", "stop")));
            for (var entry : TOGGLES.entrySet()) {
                String key = entry.getKey();
                String[] path = ("player player " + entry.getValue()).split(" ");
                var target = Commands.argument("name", string())
                        .executes(ctx -> toggleAction(ctx.getSource(), StringArgumentType.getString(ctx, "name"), key, 0));
                if (entry.getValue().endsWith(" interval")) {
                    target.then(Commands.argument("ticks", integer(1))
                            .executes(ctx -> toggleAction(ctx.getSource(), StringArgumentType.getString(ctx, "name"),
                                    key, IntegerArgumentType.getInteger(ctx, "ticks"))));
                }
                toggle.then(Commands.literal(key).requires(requirement(source -> canUse(root, source, path)
                        && (!key.equals("sneak") || canUse(root, source, "player", "player", "unsneak")))).then(target));
            }
            dispatcher.register(toggle);
            var once = Commands.literal("opcAction")
                    .requires(requirement(source -> canUse(root, source, "playerManager", "list")));
            SINGLE_ACTIONS.forEach((key, command) -> {
                String[] path = ("player player " + command).split(" ");
                once.then(Commands.literal(key).requires(requirement(source -> canUse(root, source, path)))
                        .then(Commands.argument("name", string())
                                .executes(ctx -> singleAction(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "name"), key))));
            });
            dispatcher.register(once);
            dispatcher.register(Commands.literal("opcRenameGroup")
                    .requires(requirement(source -> canUse(root, source, "playerManager", "group", "add")
                            && canUse(root, source, "playerManager", "group", "remove")))
                    .then(Commands.argument("old", string())
                            .then(Commands.argument("name", string())
                                    .executes(context -> renameGroup(context.getSource(),
                                            StringArgumentType.getString(context, "old"),
                                            StringArgumentType.getString(context, "name"))))));
            var group = Commands.literal("opcGroup")
                    .requires(requirement(source -> canUse(root, source, "playerManager", "list")));
            for (String action : List.of("spawn", "disconnect")) {
                boolean disconnect = action.equals("disconnect");
                group.then(Commands.literal(action)
                        .requires(requirement(source -> disconnect ? canUse(root, source, "player", "player", "kill")
                                : canUse(root, source, "playerManager", "spawn")))
                        .then(Commands.argument("group", string())
                                .executes(context -> runGroup(context.getSource(),
                                        StringArgumentType.getString(context, "group"), disconnect))));
            }
            group.then(Commands.literal("set")
                    .requires(requirement(source -> canUse(root, source, "playerManager", "group", "add")))
                    .then(Commands.argument("player", string())
                            .then(Commands.argument("group", string())
                                    .executes(context -> changeGroup(root, context.getSource(),
                                            StringArgumentType.getString(context, "player"),
                                            StringArgumentType.getString(context, "group"))))));
            group.then(Commands.literal("clear")
                    .requires(requirement(source -> canUse(root, source, "playerManager", "group", "remove")))
                    .then(Commands.argument("player", string())
                            .executes(context -> changeGroup(root, context.getSource(),
                                    StringArgumentType.getString(context, "player"), null))));
            dispatcher.register(group);
        });
        PayloadTypeRegistry.serverboundPlay().register(Request.ID, Request.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Response.ID, Response.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ScheduleRequest.ID, ScheduleRequest.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ScheduleResponse.ID, ScheduleResponse.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Query.ID, Query.CODEC);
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

    private static void players(ServerPlayer player, int sequence, String target, boolean details) {
        if (!ServerPlayNetworking.canSend(player, Response.ID)) return;
        var source = player.createCommandSourceStack();
        MinecraftServer server = source.getServer();
        var root = dispatcher(server).getRoot();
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

    private static void schedules(ServerPlayer player, int sequence, String target, boolean split) {
        if (!ServerPlayNetworking.canSend(player, ScheduleResponse.ID)) return;
        try {
            sendSchedules(sequence, player.createCommandSourceStack(), target, split,
                    response -> ServerPlayNetworking.send(player, response));
        } catch (RuntimeException exception) {
            OrgPlayerController.LOGGER.error("Could not read schedules", exception);
            ServerPlayNetworking.send(player, new ScheduleResponse(sequence, "error", false, ""));
        }
    }

    private static void sendSchedules(int sequence, CommandSourceStack source, String target,
                                      boolean split, Consumer<ScheduleResponse> send) {
        MinecraftServer server = source.getServer();
        CommandNode<CommandSourceStack> root = dispatcher(server).getRoot();
        if (!canUse(root, source, "playerManager", "schedule", "list")) {
            send.accept(new ScheduleResponse(sequence, "denied", false, ""));
            return;
        }
        List<ScheduleRow> rows = ServerComponentCoordinator.of(server).getServerTaskManager()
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

    public static CommandDispatcher<CommandSourceStack> dispatcher(MinecraftServer server) {
        //? if <26.4 {
        return server.getCommands().getDispatcher();
        //?} else {
        /*return ((carpet.fakes.CommandsInterface) server.getCommands()).carpet$getDispatcher();
        *///?}
    }

    // 26.4 converts command requirements when building the parse and suggestion trees.
    private static Predicate<CommandSourceStack> requirement(Predicate<CommandSourceStack> check) {
        //? if <26.4 {
        return check;
        //?} else {
        /*return new carpet.helpers.CommandSourceRequirement<>(check);
        *///?}
    }

    static boolean canUse(CommandNode<CommandSourceStack> node, CommandSourceStack source, String... path) {
        for (String segment : path) {
            node = node.getChild(segment);
            if (node == null || !node.canUse(source)) {
                return false;
            }
        }
        return true;
    }

    private static int renameGroup(CommandSourceStack source, String oldName, String newName) {
        List<FakePlayerSerializer> records = ServerComponentCoordinator.of(source.getServer()).getPlayerSerializationManager().listAll();
        List<FakePlayerSerializer> members = records.stream()
                .filter(record -> record.getGroups().contains(oldName)).toList();
        if (newName.isBlank() || !newName.equals(newName.strip()) || newName.length() > 64
                || records.stream().anyMatch(record -> record.getGroups().contains(newName))) {
            source.sendFailure(Component.translatable("gui.org-player-controller.rename_invalid"));
            return 0;
        }
        if (members.isEmpty()) {
            source.sendFailure(Component.translatable("gui.org-player-controller.rename_missing"));
            return 0;
        }
        for (FakePlayerSerializer member : members) {
            member.removeFromGroup(oldName);
            member.addToGroup(newName);
        }
        source.sendSuccess(() -> Component.translatable("gui.org-player-controller.rename_success", newName), false);
        return members.size();
    }

    private static int changeGroup(CommandNode<CommandSourceStack> root, CommandSourceStack source,
                                   String playerName, String target) {
        var manager = ServerComponentCoordinator.of(source.getServer()).getPlayerSerializationManager();
        FakePlayerSerializer player = manager.get(playerName).orElse(null);
        if (player == null) {
            source.sendFailure(Component.translatable("gui.org-player-controller.group_record_missing", playerName));
            return 0;
        }
        if (target != null && (target.isBlank() || ((target.length() > 64 || !target.equals(target.strip()))
                && manager.listAll().stream().noneMatch(record -> record.getGroups().contains(target))))) {
            source.sendFailure(Component.translatable("gui.org-player-controller.group_name_invalid"));
            return 0;
        }
        List<String> previous = player.getGroups().stream()
                .filter(name -> name != null && !name.isBlank() && !name.equals(target)).toList();
        if (!previous.isEmpty() && !canUse(root, source, "playerManager", "group", "remove")) {
            source.sendFailure(Component.translatable("gui.org-player-controller.group_change_denied"));
            return 0;
        }
        if (target != null && !player.getGroups().contains(target)) {
            player.addToGroup(target);
        }
        previous.forEach(player::removeFromGroup);
        source.sendSuccess(() -> target == null
                ? Component.translatable("gui.org-player-controller.group_clear_success", player.getName())
                : Component.translatable("gui.org-player-controller.group_set_success", player.getName(), target), false);
        return 1;
    }

    private static int runGroup(CommandSourceStack source, String group, boolean disconnect) {
        MinecraftServer server = source.getServer();
        return GroupJobs.enqueue(server, source, group, disconnect);
    }

    private static List<PlayerRow> readPlayers(MinecraftServer server, String target, boolean details) {
        Map<String, PlayerRow> rows = new LinkedHashMap<>();
        var manager = ServerComponentCoordinator.of(server).getPlayerSerializationManager();
        var records = target == null ? manager.listAll() : manager.get(target).stream().toList();
        for (FakePlayerSerializer saved : records) {
            String name = saved.getName();
            JsonObject data = details ? saved.toJson() : null;
            Map<String, Integer> startup = new LinkedHashMap<>();
            if (data != null && data.has("startup_action")) {
                for (JsonElement element : data.getAsJsonArray("startup_action")) {
                    JsonObject action = element.getAsJsonObject();
                    JsonObject function = action.getAsJsonObject("function");
                    if (function != null && function.has("value") && function.get("value").isJsonPrimitive()) {
                        String value = function.get("value").getAsString();
                        if (List.of("use", "attack", "kill").contains(value)) {
                            startup.put(value, action.get("delay").getAsInt());
                        }
                    }
                }
            }
            ServerPlayer online = server.getPlayerList().getPlayerByName(name);
            rows.put(name.toLowerCase(Locale.ROOT),
                    new PlayerRow(name, online != null, true, online instanceof EntityPlayerMPFake,
                            saved.isAutologin(),
                            Objects.toString(saved.getComment(), ""), saved.getGroups().stream()
                                    .filter(Objects::nonNull)
                                    .filter(group -> !group.isBlank())
                                    .sorted().toList(), Map.copyOf(startup),
                            !details ? null : online == null ? new PlayerLocation(data)
                                    : online instanceof EntityPlayerMPFake ? new PlayerLocation(online) : null,
                            details ? ControlState.read(online) : null,
                            details && online instanceof EntityPlayerMPFake ? PlayerHealth.read(online) : null));
        }
        var players = server.getPlayerList();
        if (target != null) {
            addOnline(rows, players.getPlayerByName(target), details);
        } else {
            for (var online : players.getPlayers()) addOnline(rows, online, details);
        }
        return List.copyOf(rows.values());
    }

    private static void addOnline(Map<String, PlayerRow> rows, ServerPlayer online, boolean details) {
        if (!(online instanceof EntityPlayerMPFake)) return;
        String name = online.getScoreboardName();
        rows.computeIfAbsent(name.toLowerCase(Locale.ROOT), ignored -> new PlayerRow(
                name, true, false, true, false, "", List.of(), Map.of(),
                details ? new PlayerLocation(online) : null, details ? ControlState.read(online) : null,
                details ? PlayerHealth.read(online) : null));
    }

    public record PlayerLocation(String dimension, int x, int y, int z) {
        public PlayerLocation(ServerPlayer player) {
            this(player.level().dimension().identifier().toString(),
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

    private static int singleAction(CommandSourceStack source, String name, String key) {
        var player = source.getServer().getPlayerList().getPlayerByName(name);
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

    private static int toggleAction(CommandSourceStack source, String name, String key, int ticks) {
        var player = source.getServer().getPlayerList().getPlayerByName(name);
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

        private static ControlState read(ServerPlayer player) {
            if (!(player instanceof EntityPlayerMPFake)) {
                return null;
            }
            var pack = ((ServerPlayerInterface) player).getActionPack();
            var accessor = (ActionPackAccessor) pack;
            var actions = accessor.opc$getActions();
            return new ControlState(interval(actions.get(ActionType.ATTACK)), interval(actions.get(ActionType.USE)),
                    player.isShiftKeyDown(), accessor.opc$getForward(), accessor.opc$getStrafing(),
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
        private static PlayerHealth read(ServerPlayer player) {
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
