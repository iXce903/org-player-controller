package com.ixce.orgplayercontroller;

import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import com.ixce.orgplayercontroller.PlayerListNetwork.ScheduleRow;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;

public class ControllerTest {
    private final ScheduleRow a = new ScheduleRow("Alice", "logout", 100);
    private final ScheduleRow b = new ScheduleRow("Bob", "login", 20);

    @Test public void toggleHighlightsAreIndependent() {
        var state = new PlayerListNetwork.ControlState(1, 1, true, 1, -1, true, false);
        for (String key : List.of("interval", "use", "forward", "right", "sneak")) assertTrue(key, state.running(key));
        for (String key : List.of("attack", "use_interval", "backward", "left", "turn_left", "stop")) assertFalse(key, state.running(key));
        var previous = new PlayerListNetwork.ControlState(1, 10, false);
        assertTrue(previous.running("attack"));
        assertTrue(previous.running("use_interval"));
    }

    @Test public void delayConversionsAreSafeForTicks() {
        assertEquals(42, ControllerLogic.DelayUnit.SECONDS.seconds(42));
        assertEquals(120, ControllerLogic.DelayUnit.MINUTES.seconds(2));
        assertEquals(7200, ControllerLogic.DelayUnit.HOURS.seconds(2));
        for (var unit : ControllerLogic.DelayUnit.values()) {
            int max = Integer.MAX_VALUE / 20 / unit.seconds(1);
            assertTrue(unit.seconds(max) * 20 > 0);
            assertEquals(0, unit.seconds(max + 1));
            assertEquals(0, unit.seconds(0));
            assertEquals(0, unit.seconds(-1));
            assertEquals(0, unit.seconds(Integer.MAX_VALUE));
        }
    }

    @Test public void sortIsStableAndDoesNotChangeSource() {
        var z = new PlayerRow("Zed", false, true, false, false, "note", List.of("Farm"), Map.of(), null, null, null);
        var b = new PlayerRow("Bob", true, true, true, false, "", List.of(), Map.of(), null, null, null);
        var a = new PlayerRow("alice", true, true, true, false, "", List.of(), Map.of(), null, null, null);
        var rows = List.of(z, b, a);
        assertEquals(List.of(b, a, z), ControllerLogic.Sort.ONLINE.apply(rows));
        assertEquals(List.of(a, b, z), ControllerLogic.Sort.NAME.apply(rows));
        assertEquals(List.of(z, b, a), ControllerLogic.Sort.DEFAULT.apply(rows));
    }

    @Test public void individualSchedulesNeverIncludeAnotherPlayer() {
        assertEquals(List.of(b), ControllerLogic.schedules(List.of(a, b), "BOB", ""));
        assertTrue(ControllerLogic.schedules(List.of(a), "Bob", "").isEmpty());
    }

    @Test public void globalSchedulesSearchAndSort() {
        assertEquals(List.of(b, a), ControllerLogic.schedules(List.of(a, b), null, ""));
        assertEquals(List.of(a), ControllerLogic.schedules(List.of(a, b), null, " LIC "));
    }

    @Test public void humanOccupantCannotExposeTelemetry() {
        var row = new PlayerRow("Alice", true, true, false, false, "", List.of(), Map.of(),
                new PlayerListNetwork.PlayerLocation("test", 1, 2, 3),
                new PlayerListNetwork.ControlState(1, 1, false), new PlayerListNetwork.PlayerHealth(10, 20));
        assertTrue(row.occupied());
        assertNull(row.location());
        assertNull(row.control());
        assertNull(row.health());
    }

    @Test public void renamePreservesOtherFilters() {
        assertEquals("new", ControllerLogic.renamed("old", "old", "new"));
        assertEquals("other", ControllerLogic.renamed("other", "old", "new"));
        assertNull(ControllerLogic.renamed(null, "old", "new"));
    }

    @Test public void splitDoesNotBreakEmojiAndRoundTrips() {
        String data = "中".repeat(JsonParts.LIMIT - 1) + "🌸" + "a".repeat(JsonParts.LIMIT);
        List<String> parts = new ArrayList<>();
        JsonParts.send(data, (status, part) -> {
            if (status.equals("part")) {
                assertFalse(Character.isHighSurrogate(part.charAt(part.length() - 1)));
                assertTrue(part.length() <= JsonParts.LIMIT);
                parts.add(part);
            }
        });
        assertEquals(3, parts.size());
        JsonParts buffer = new JsonParts();
        parts.forEach(buffer::append);
        assertEquals(data, buffer.finish(Integer.toString(data.length())));
    }

    @Test public void truncatedResponseIsRejected() {
        JsonParts buffer = new JsonParts();
        buffer.append("[");
        assertThrows(IllegalArgumentException.class, () -> buffer.finish("2"));
    }

    @Test public void shortResponseUsesOnePacket() {
        JsonParts.send("[]", (status, json) -> {
            assertEquals("ok", status);
            assertEquals("[]", json);
        });
    }

    @Test public void groupJobsSkipHumansAndAlreadySatisfiedTargets() {
        assertFalse(ControllerLogic.eligible(true, true, false));
        assertFalse(ControllerLogic.eligible(false, true, false));
        assertFalse(ControllerLogic.eligible(true, false, false));
        assertFalse(ControllerLogic.eligible(false, true, true));
        assertTrue(ControllerLogic.eligible(false, false, false));
        assertTrue(ControllerLogic.eligible(true, true, true));
    }

    @Test public void statusAndExactGroupFiltersCompose() {
        PlayerRow one = new PlayerRow("abc", true, true, true, false, "Pump", List.of("farm"),
                Map.of(), null, null, null);
        PlayerRow two = new PlayerRow("abc2", false, true, false, false, "", List.of("farm2"),
                Map.of(), null, null, null);
        var rows = List.of(one, two);
        assertEquals(List.of(one), ControllerLogic.players(rows, null, "farm", "farm", ""));
        assertEquals(List.of(one), ControllerLogic.players(rows, true, null, "PUMP", ""));
        assertEquals(List.of(two), ControllerLogic.players(rows, false, null, "FARM", ""));
        assertSame(rows, ControllerLogic.players(rows, null, null, "", ""));
    }

    @Test public void scheduleListLargerThanPacketRemainsComplete() {
        var gson = new com.google.gson.Gson();
        var rows = java.util.stream.IntStream.range(0, 10000)
                .mapToObj(i -> new ScheduleRow("bot_" + i, "login", i)).toList();
        String json = gson.toJson(rows);
        assertTrue(json.length() > JsonParts.LIMIT);
        var buffer = new JsonParts();
        List<ScheduleRow> result = new ArrayList<>();
        JsonParts.send(json, (status, part) -> {
            if ("part".equals(status)) buffer.append(part);
            else result.addAll(List.of(gson.fromJson(buffer.finish(part), ScheduleRow[].class)));
        });
        assertEquals(rows, result);
    }

    @Test public void emptyAndOversizedFragmentsAreRejected() {
        var buffer = new JsonParts();
        assertThrows(IllegalArgumentException.class, () -> buffer.append(""));
        assertThrows(IllegalArgumentException.class, () -> buffer.append("x".repeat(JsonParts.LIMIT + 1)));
        assertThrows(IllegalArgumentException.class, () -> buffer.finish("0"));
    }

    @Test public void batchesTrackOverlappingNamesIndependently() {
        var a = new ControllerLogic.Batch("A_", 3, 1);
        var b = new ControllerLogic.Batch("a_", 2, 4);
        assertTrue(a.observe("a_2"::equals));
        assertFalse(a.observe("a_2"::equals));
        assertEquals(2, a.remaining());
        assertEquals(3, b.remaining());
        assertTrue(b.observe("a_2"::equals));
        assertEquals(2, b.remaining());
        for (int i = 1; i < 1300; i++) assertFalse(a.expired());
        assertTrue(a.expired());
        assertFalse(b.expired());
    }

    @Test public void generatedNameIncludesSeparatorAndLongestNumber() {
        assertTrue(ControllerLogic.fitsName("abcdefghijklm", 99, 16));
        assertFalse(ControllerLogic.fitsName("abcdefghijklm", 100, 16));
        assertTrue(ControllerLogic.fitsName("abcdefghijklm_", 99, 16));
        assertTrue(ControllerLogic.fitsName("abcdefghijklm", 100, 40));
        assertThrows(IllegalArgumentException.class, () -> new ControllerLogic.Batch("A_", 1, 257));
    }

    @Test public void verificationWaitDoesNotConsumeDispatchBudget() {
        var jobs = new java.util.ArrayDeque<>(List.of(1, 2, 3, 4));
        assertEquals(Integer.valueOf(3), ControllerLogic.nextReady(jobs, n -> n >= 3));
        assertEquals(List.of(4, 1, 2), List.copyOf(jobs));
        assertNull(ControllerLogic.nextReady(jobs, n -> false));
        assertEquals(List.of(4, 1, 2), List.copyOf(jobs));
    }

    @Test public void rosterIndexHandlesTenThousandRowsAndRemoval() {
        List<PlayerRow> rows = new ArrayList<>();
        for (int i = 0; i < 10000; i++) rows.add(new PlayerRow("Bot" + i, true, true, true, false,
                "", List.of(), Map.of(), null, null, null));
        var index = ControllerLogic.index(rows);
        assertEquals(10000, index.size());
        assertEquals(Integer.valueOf(9999), index.get("bot9999"));
        rows.removeFirst();
        var updated = ControllerLogic.index(rows);
        assertFalse(updated.containsKey("bot0"));
        assertEquals(Integer.valueOf(9998), updated.get("bot9999"));
    }

    @Test public void rosterFingerprintIncludesUnicodeAndChanges() {
        String digest = JsonParts.fingerprint("玩家");
        assertEquals(64, digest.length());
        assertEquals(digest, JsonParts.fingerprint("玩家"));
        assertNotEquals(digest, JsonParts.fingerprint("玩家2"));
    }
}
