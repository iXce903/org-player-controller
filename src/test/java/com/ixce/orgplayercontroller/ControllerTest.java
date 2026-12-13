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
}
