package net.disastermc.sfc;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** Pure logic with no server dependency, so it can be tested on its own. */
public final class Logic {
    private Logic() {}

    public static String clock(long seconds) {
        long s = Math.max(0, seconds);
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%02d:%02d", s / 60, s % 60);
    }

    public static String runTime(long millis) {
        return String.format("%02d:%02d.%03d", millis / 60000, millis / 1000 % 60, millis % 1000);
    }

    public static int remaining(int followers, int goal) {
        return Math.max(0, goal - followers);
    }

    /** Milestones reached by now that have not been announced yet. */
    public static List<Integer> newMilestones(List<Integer> all, List<Integer> done, int followers) {
        List<Integer> out = new ArrayList<>();
        for (int m : all) if (followers >= m && !done.contains(m)) out.add(m);
        out.sort(Integer::compare);
        return out;
    }

    public static long secondsToMidnight(ZonedDateTime now) {
        ZonedDateTime next = now.toLocalDate().plusDays(1).atStartOfDay(now.getZone());
        return Math.max(1, Duration.between(now, next).toSeconds());
    }
}
