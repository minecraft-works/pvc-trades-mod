package com.minecraftworks.pvctrades.route;

import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * The game log's lines about the route ("[pvctrades] route: …"), to tell afterwards why the route's next stop changed,
 * why the route went empty, and how a stop was ticked off. At most {@link #MAX_LINES} lines a
 * {@link #WINDOW_MS}; the next line allowed says how many were left out. Used on one thread.
 */
public final class RouteLog {
    /** Most lines in one window. */
    public static final int MAX_LINES = 30;
    /** The window the lines are counted in. */
    public static final long WINDOW_MS = 60_000;

    private static final String PREFIX = "[pvctrades] route: ";

    private long windowStart = Long.MIN_VALUE;
    private int lines;
    private int suppressed;

    /**
     * The line to log now, {@code null} when the window's lines are used up (it is counted, and told with the next one
     * allowed).
     */
    public @Nullable String take(String text, long now) {
        if (windowStart == Long.MIN_VALUE || now - windowStart >= WINDOW_MS) {
            windowStart = now;
            lines = 0;
        }
        if (lines >= MAX_LINES) {
            suppressed++;
            return null;
        }
        lines++;
        String line = PREFIX + text;
        if (suppressed > 0) {
            line += " (" + suppressed + " earlier lines left out)";
            suppressed = 0;
        }
        return line;
    }

    /**
     * The route's next stop changed, e.g. "next stop changed (move re-plan) at 2476,75,-1830 overworld: 1× A from Ann
     * at 1864,64,-1816 overworld 612 m → 1× B from Bob at … · 50 open, dynamic, 0 fixed, plan at 1796735000000".
     *
     * @param before the earlier next stop, {@code null} when the route was empty
     */
    public static String firstChanged(
            String reason, Position player, @Nullable Stop before, Stop after, int open, RoutePlan plan) {
        return "next stop changed (" + reason + ") at " + place(player) + ": "
                + (before == null ? "none" : stop(before, player)) + " → " + stop(after, player) + " · " + open
                + " open, " + plan.mode().wire() + ", " + plan.fixed() + " fixed, plan at " + plan.at();
    }

    /** The route went empty, e.g. "route empty (no player: loading or changing world), was 50 stops". */
    public static String emptied(String why, int was) {
        return "route empty (" + why + "), was " + was + (was == 1 ? " stop" : " stops");
    }

    /**
     * A stop was ticked off, e.g. "ticked off 1× A from Ann at 100,64,200 overworld: player at 102.3,65.0,201.0
     * overworld, 2.5 blocks away, 1.0 up, after 5.0 s there".
     *
     * @param dwell how long the player stayed in range (ms)
     */
    public static String tickedOff(Stop stop, Position player, long dwell) {
        Position place = stop.place();
        return String.format(
                Locale.ROOT,
                "ticked off %s: player at %.1f,%.1f,%.1f %s, %.1f blocks away, %.1f %s, after %.1f s there",
                stop(stop, player),
                player.x(),
                player.y(),
                player.z(),
                player.world(),
                Math.hypot(place.x() - player.x(), place.z() - player.z()),
                Math.abs(place.y() - player.y()),
                place.y() >= player.y() ? "up" : "down",
                dwell / 1000.0);
    }

    /** e.g. "1× Elytra from Ann at 100,64,200 overworld 224 m" (overworld blocks from the player, as the planner counts). */
    static String stop(Stop stop, Position player) {
        String seller = stop.seller();
        return RouteText.item(stop) + (seller == null ? "" : " from " + seller) + " at " + place(stop.place()) + " "
                + Math.round(RouteOptimizer.distance(player, stop.place())) + " m";
    }

    private static String place(Position place) {
        return Math.round(Math.floor(place.x())) + "," + Math.round(Math.floor(place.y())) + ","
                + Math.round(Math.floor(place.z())) + " " + place.world();
    }
}
