package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * When the player reaches a stop (as on the website): once they have stayed within
 * {@link RoutePlanner#ARRIVAL_DISTANCE} of it ({@link RoutePlanner#hasArrived}) for {@link #DWELL_MS} without leaving.
 * Leaving starts it over. A stop is reached once a visit: one collected when the time is up, or unticked elsewhere
 * afterwards, stays as it is until the player leaves and comes back. So does a stop unticked while the player is at it
 * (ADR-050 in the web repo): it is not reached again by standing there until the player has been away from it. Times
 * are the client's clock, so lag doesn't change them. Used on one thread.
 */
public final class ArrivalTimer {
    /** How long the player stays at a stop before it is reached. */
    public static final long DWELL_MS = 5_000;

    /** Per stop in range: since when; the stops whose visit is over (reached, collected then, or unticked there). */
    private final Map<String, Long> since = new HashMap<>();

    private final Set<String> done = new HashSet<>();
    /** The {@code progress} keys of the last update: a stop no longer in it was unticked. */
    private Set<String> lastCollected = Set.of();

    /**
     * The stops reached now: in range for {@link #DWELL_MS} and not collected.
     *
     * @param stops the cart's stops bought at least once
     * @param collected the keys of the {@code progress} collection
     * @param now the client's clock, in milliseconds
     */
    public List<Stop> update(Iterable<Stop> stops, Set<String> collected, Position player, long now) {
        Set<String> here = new HashSet<>();
        List<Stop> reached = new ArrayList<>();
        for (Stop stop : stops) {
            if (!RoutePlanner.hasArrived(stop, player)) {
                continue;
            }
            String key = stop.key();
            here.add(key);
            if (lastCollected.contains(key) && !collected.contains(key)) {
                // Unticked by hand while the player is here: open until they have been away
                done.add(key);
            }
            long from = since.computeIfAbsent(key, k -> now);
            if (now - from >= DWELL_MS && done.add(key) && !collected.contains(key)) {
                reached.add(stop);
            }
        }
        since.keySet().retainAll(here);
        done.retainAll(here);
        lastCollected = Set.copyOf(collected);
        return reached;
    }

    /**
     * How long the player still has to stay at a stop, in milliseconds; {@code -1} when they aren't in range or its
     * visit is over.
     */
    public long remaining(String key, long now) {
        Long from = since.get(key);
        return from == null || done.contains(key) ? -1 : Math.max(0, DWELL_MS - (now - from));
    }

    /** How long the player has been at a stop (ms), {@code -1} when not in range. */
    public long dwell(String key, long now) {
        Long from = since.get(key);
        return from == null ? -1 : now - from;
    }

    /** Forgets every visit, e.g. when the player leaves the server. */
    public void clear() {
        since.clear();
        done.clear();
        lastCollected = Set.of();
    }
}
