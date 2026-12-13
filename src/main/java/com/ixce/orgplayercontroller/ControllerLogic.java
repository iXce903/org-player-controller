package com.ixce.orgplayercontroller;

import com.ixce.orgplayercontroller.PlayerListNetwork.ScheduleRow;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class ControllerLogic {
    private ControllerLogic() {}

    public static List<ScheduleRow> schedules(List<ScheduleRow> rows, String target, String query) {
        String search = query.strip().toLowerCase(Locale.ROOT);
        return rows.stream().filter(row -> target == null
                        ? row.name().toLowerCase(Locale.ROOT).contains(search)
                        : target.equalsIgnoreCase(row.name()))
                .sorted(Comparator.comparingLong(ScheduleRow::remainingTicks)).toList();
    }

    public static List<PlayerRow> players(List<PlayerRow> rows, Boolean online, String group,
                                          String search, String ungrouped) {
        String query = search.strip().toLowerCase(Locale.ROOT);
        boolean matchesEmpty = ungrouped.toLowerCase(Locale.ROOT).contains(query);
        if (online == null && group == null && query.isEmpty()) return rows;
        return rows.stream().filter(row -> online == null || row.online() == online)
                .filter(row -> group != null ? row.groups().contains(group)
                        : query.isEmpty() || row.name().toLowerCase(Locale.ROOT).contains(query)
                        || row.comment().toLowerCase(Locale.ROOT).contains(query)
                        || row.groups().stream().anyMatch(g -> g.toLowerCase(Locale.ROOT).contains(query))
                        || (row.groups().isEmpty() && matchesEmpty))
                .toList();
    }

    public static boolean eligible(boolean disconnect, boolean online, boolean fake) {
        return disconnect ? online && fake : !online;
    }

    public static String renamed(String value, String oldName, String newName) {
        return oldName.equals(value) ? newName : value;
    }
}
