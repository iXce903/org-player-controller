package com.ixce.orgplayercontroller;

import carpet.fakes.ServerPlayerInterface;
import carpet.helpers.EntityPlayerActionPack.Action;
import carpet.helpers.EntityPlayerActionPack.ActionType;
import carpet.patches.EntityPlayerMPFake;
import com.ixce.orgplayercontroller.mixin.ActionPackAccessor;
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
    private static final int MAX_JSON_LENGTH = 262_144;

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
            if (json.length() <= MAX_JSON_LENGTH) {
                send.accept(new Response(sequence, "ok", json));
                return;
            }
            for (int start = 0; start < json.length();) {
                int end = start + Math.min(MAX_JSON_LENGTH, json.length() - start);
                if (end < json.length() && Character.isHighSurrogate(json.charAt(end - 1))) {
                    end--;
                }
                send.accept(new Response(sequence, "part", json.substring(start, end)));
                start = end;
            }
            send.accept(new Response(sequence, "complete", Integer.toString(json.length())));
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
        ServerPlayNetworking.registerGlobalReceiver(ScheduleRequest.ID, (request, context) -> {
            ServerPlayerEntity player = context.player();
            if (ServerPlayNetworking.canSend(player, ScheduleResponse.ID)) {
                ServerPlayNetworking.send(player, readScheduleResponse(request.sequence(), player.getCommandSource()));
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(Request.ID, (request, context) -> {
            ServerPlayerEntity player = context.player();
            if (!ServerPlayNetworking.canSend(player, Response.ID)) {
                return;
            }
            var source = player.getCommandSource();
            MinecraftServer server = source.getServer();
            CommandNode<ServerCommandSource> node = server.getCommandManager().getDispatcher().getRoot();
            for (String literal : List.of("playerManager", "list")) {
                var child = node.getChild(literal);
                if (child == null || !child.canUse(source)) {
                    ServerPlayNetworking.send(player, new Response(request.sequence(), "denied", ""));
                    return;
                }
                node = child;
            }
            try {
                Response.sendRows(request.sequence(), readPlayers(server),
                        response -> ServerPlayNetworking.send(player, response));
            } catch (RuntimeException exception) {
                OrgPlayerController.LOGGER.error("Could not read player manager records", exception);
                ServerPlayNetworking.send(player, new Response(request.sequence(), "error", ""));
            }
        });
    }

    private static ScheduleResponse readScheduleResponse(int sequence, ServerCommandSource source) {
        MinecraftServer server = source.getServer();
        CommandNode<ServerCommandSource> root = server.getCommandManager().getDispatcher().getRoot();
        if (!canUse(root, source, "playerManager", "schedule", "list")) {
            return new ScheduleResponse(sequence, "denied", false, "");
        }
        List<ScheduleRow> rows = ServerComponentCoordinator.getCoordinator(server).getServerTaskManager()
                .stream(PlayerScheduleTask.class)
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
        if (json.length() > MAX_JSON_LENGTH) {
            return new ScheduleResponse(sequence, "error", false, "");
        }
        return new ScheduleResponse(sequence, "ok", canUse(root, source, "playerManager", "schedule", "cancel"), json);
    }

    private static boolean canUse(CommandNode<ServerCommandSource> node, ServerCommandSource source, String... path) {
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
        int count = 0;
        for (FakePlayerSerializer member : FetcherUtils.getFakePlayerSerializationManager(server).list()) {
            if (!member.getGroups().contains(group)) {
                continue;
            }
            String name = member.getFakePlayerName();
            ServerPlayerEntity online = server.getPlayerManager().getPlayer(name);
            if (disconnect ? online instanceof EntityPlayerMPFake : online == null) {
                String argument = StringArgumentType.escapeIfRequired(name);
                server.getCommandManager().executeWithPrefix(source, disconnect
                        ? "player " + argument + " kill" : "playerManager spawn " + argument);
                count++;
            }
        }
        if (count == 0) {
            source.sendFeedback(() -> Text.translatable("gui.org-player-controller.group_no_targets", group), false);
        }
        return count;
    }

    private static List<PlayerRow> readPlayers(MinecraftServer server) {
        Map<String, PlayerRow> rows = new LinkedHashMap<>();
        for (FakePlayerSerializer saved : FetcherUtils.getFakePlayerSerializationManager(server).list()) {
            String name = saved.getFakePlayerName();
            JsonObject data = saved.toJson();
            Map<String, Integer> startup = new LinkedHashMap<>();
            if (data.has("startup")) {
                for (JsonElement element : data.getAsJsonArray("startup")) {
                    JsonObject action = element.getAsJsonObject();
                    startup.put(action.get("action").getAsString(), action.get("delay").getAsInt());
                }
            }
            ServerPlayerEntity online = server.getPlayerManager().getPlayer(name);
            rows.put(name.toLowerCase(Locale.ROOT),
                    new PlayerRow(name, online != null, true, online instanceof EntityPlayerMPFake,
                            data.get("autologin").getAsBoolean(),
                            saved.hasComment() ? saved.getComment() : "", saved.getGroups().stream()
                                    .filter(Objects::nonNull)
                                    .filter(group -> !group.isBlank())
                                    .sorted().toList(), Map.copyOf(startup), online == null ? new PlayerLocation(data) : new PlayerLocation(online), ControlState.read(online), PlayerHealth.read(online)));
        }
        for (ServerPlayerEntity online : server.getPlayerManager().getPlayerList()) {
            if (online instanceof EntityPlayerMPFake) {
                String name = online.getName().getString();
                rows.putIfAbsent(name.toLowerCase(Locale.ROOT), new PlayerRow(name, true, false, true, false, "", List.of(), Map.of(), new PlayerLocation(online), ControlState.read(online), PlayerHealth.read(online)));
            }
        }
        return List.copyOf(rows.values());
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

    public record ControlState(int attackInterval, int useInterval, boolean sneaking) {
        private static ControlState read(ServerPlayerEntity player) {
            if (!(player instanceof EntityPlayerMPFake)) {
                return null;
            }
            var pack = ((ServerPlayerInterface) player).getActionPack();
            var actions = ((ActionPackAccessor) pack).opc$getActions();
            return new ControlState(interval(actions.get(ActionType.ATTACK)), interval(actions.get(ActionType.USE)),
                    player.isSneaking());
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
        public PlayerRow withoutLocation() {
            return new PlayerRow(this.name, this.online, this.saved, this.fake, this.autoLogin,
                    this.comment, this.groups, this.startup, null, null, null);
        }
    }
}
