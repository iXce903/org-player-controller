package com.ixce.orgplayercontroller;

import com.ixce.orgplayercontroller.PlayerListNetwork.ScheduleRow;
import com.ixce.orgplayercontroller.PlayerListNetwork.PlayerRow;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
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

    public enum Sort {
        DEFAULT, ONLINE, NAME;

        public List<PlayerRow> apply(List<PlayerRow> rows) {
            return switch (this) {
                case DEFAULT -> rows;
                case ONLINE -> rows.stream().sorted(Comparator.comparing(PlayerRow::online).reversed()).toList();
                case NAME -> rows.stream().sorted(Comparator.comparing(PlayerRow::name, String.CASE_INSENSITIVE_ORDER)).toList();
            };
        }
    }

    public enum DelayUnit {
        SECONDS(1), MINUTES(60), HOURS(3600);

        private final int multiplier;

        DelayUnit(int multiplier) {
            this.multiplier = multiplier;
        }

        public int seconds(int amount) {
            return amount > 0 && amount <= Integer.MAX_VALUE / 20 / multiplier ? amount * multiplier : 0;
        }
    }

    public static boolean eligible(boolean disconnect, boolean online, boolean fake) {
        return disconnect ? online && fake : !online;
    }

    public static String renamed(String value, String oldName, String newName) {
        return oldName.equals(value) ? newName : value;
    }

    static <T> T nextReady(ArrayDeque<T> queue, Predicate<T> ready) {
        for (int i = queue.size(); i > 0; i--) {
            T item = queue.removeFirst();
            if (ready.test(item)) return item;
            queue.addLast(item);
        }
        return null;
    }

    public static Map<String, Integer> index(List<PlayerRow> rows) {
        Map<String, Integer> result = new HashMap<>();
        for (int i = 0; i < rows.size(); i++) result.put(rows.get(i).name().toLowerCase(Locale.ROOT), i);
        return result;
    }

    public static boolean fitsName(String prefix, int last, int limit) {
        return prefix.length() + (prefix.endsWith("_") ? 0 : 1) + Integer.toString(last).length() <= limit;
    }

    public static final class Batch {
        private final Set<String> pending = new HashSet<>();
        public final String label;
        public final int total;
        private int remainingTicks = 1300;

        public Batch(String prefix, int first, int last) {
            int low = Math.min(first, last), high = Math.max(first, last);
            if (low <= 0 || high == Integer.MAX_VALUE || high - low >= 256) throw new IllegalArgumentException();
            label = prefix + low + "–" + high;
            String key = prefix.toLowerCase(Locale.ROOT);
            for (int i = low; i <= high; i++) pending.add(key + i);
            total = pending.size();
        }

        public boolean observe(Predicate<String> onlineFake) { return pending.removeIf(onlineFake); }
        public int remaining() { return pending.size(); }
        public boolean expired() { return --remainingTicks <= 0; }
    }
}
