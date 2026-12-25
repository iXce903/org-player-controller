package com.ixce.orgplayercontroller;

import carpet.patches.EntityPlayerMPFake;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import boat.carpetorgaddition.periodic.ServerComponentCoordinator;

/** Server-thread only. A server shares one dispatch budget across all operators. */
final class GroupJobs {
    private static final Map<MinecraftServer, ArrayDeque<GroupJobs>> QUEUES = new IdentityHashMap<>();
    private static final int BUDGET = 5;
    private final CommandSourceStack original;
    private final UUID operator;
    private final String group;
    private final boolean disconnect;
    private final List<String> targets;
    private final List<String> submitted = new ArrayList<>();
    private int cursor;
    private int verifyAt;
    private int confirmed;

    private GroupJobs(CommandSourceStack source, String group, boolean disconnect, List<String> targets) {
        this.original = source;
        this.operator = source.getEntity() instanceof ServerPlayer player ? player.getUUID() : null;
        this.group = group;
        this.disconnect = disconnect;
        this.targets = targets;
    }

    static void register() {
        ServerLifecycleEvents.SERVER_STOPPED.register(QUEUES::remove);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var queue = QUEUES.get(server);
            if (queue == null || queue.isEmpty()) return;
            // Waiting for verification must not consume another group's dispatch slot.
            var job = ControllerLogic.nextReady(queue, candidate ->
                    candidate.cursor < candidate.targets.size() || server.getTickCount() - candidate.verifyAt >= 0);
            if (job == null) return;
            try {
                if (!job.step(server)) queue.addLast(job);
            } catch (RuntimeException e) {
                OrgPlayerController.LOGGER.error("Group job failed", e);
                job.original.sendFailure(Component.translatable("gui.org-player-controller.group_aborted"));
            }
        });
    }

    private static boolean eligible(MinecraftServer server, String name, boolean disconnect) {
        var player = server.getPlayerList().getPlayerByName(name);
        return ControllerLogic.eligible(disconnect, player != null, player instanceof EntityPlayerMPFake);
    }

    static int enqueue(MinecraftServer server, CommandSourceStack source, String group, boolean disconnect) {
        var queue = QUEUES.computeIfAbsent(server, ignored -> new ArrayDeque<>());
        if (queue.size() >= 32 || queue.stream().anyMatch(job -> job.group.equals(group))) {
            source.sendFailure(Component.translatable("gui.org-player-controller.group_busy"));
            return 0;
        }
        var names = ServerComponentCoordinator.of(server).getPlayerSerializationManager().listAll().stream()
                .filter(record -> record.getGroups().contains(group))
                .map(record -> record.getName())
                .filter(name -> eligible(server, name, disconnect)).distinct().toList();
        if (names.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("gui.org-player-controller.group_no_targets", group), false);
            return 0;
        }
        var job = new GroupJobs(source, group, disconnect, names);
        queue.addLast(job);
        job.progress(source);
        return names.size();
    }

    private void progress(CommandSourceStack source) {
        source.sendSuccess(() -> Component.translatable("gui.org-player-controller.group_progress",
                group, cursor, targets.size(), submitted.size()), false);
    }

    private boolean step(MinecraftServer server) {
        var source = original;
        if (operator != null) {
            var player = server.getPlayerList().getPlayer(operator);
            if (player == null || player != original.getEntity()) return true;
            source = player.createCommandSourceStack();
        }
        var root = PlayerListNetwork.dispatcher(server).getRoot();
        if (!PlayerListNetwork.canUse(root, source, "opcGroup", disconnect ? "disconnect" : "spawn")) {
            source.sendFailure(Component.translatable("gui.org-player-controller.group_aborted"));
            return true;
        }
        if (cursor < targets.size()) {
            var manager = ServerComponentCoordinator.of(server).getPlayerSerializationManager();
            for (int i = 0; i < BUDGET && cursor < targets.size(); i++) {
                String name = targets.get(cursor++);
                if (!eligible(server, name, disconnect) || manager.get(name)
                        .filter(record -> record.getGroups().contains(group)).isEmpty()) continue;
                String arg = StringArgumentType.escapeIfRequired(name);
                server.getCommands().performPrefixedCommand(source.withSuppressedOutput(), disconnect
                        ? "player " + arg + " kill" : "playerManager spawn " + arg);
                submitted.add(name);
            }
            if (cursor == targets.size() || cursor % 50 == 0) progress(source);
            verifyAt = server.getTickCount() + 100;
            return false;
        }
        for (int i = 0; i < BUDGET && !submitted.isEmpty(); i++) {
            var online = server.getPlayerList().getPlayerByName(submitted.removeLast());
            if (disconnect ? online == null : online instanceof EntityPlayerMPFake) confirmed++;
        }
        if (!submitted.isEmpty()) return false;
        source.sendSuccess(() -> Component.translatable("gui.org-player-controller.group_done",
                group, confirmed, targets.size() - confirmed), false);
        return true;
    }
}
