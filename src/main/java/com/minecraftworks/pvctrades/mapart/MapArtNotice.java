package com.minecraftworks.pvctrades.mapart;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * When to tell the player about new pictures: a wall of frames arrives at once, so it waits {@link #WAIT_MS}
 * for more after the first, and speaks at most every {@link #GAP_MS}.
 */
public final class MapArtNotice {
    /** How long it waits for more pictures after the first new one. */
    public static final long WAIT_MS = 5_000;
    /** Least time between two notices. */
    public static final long GAP_MS = 30_000;

    private final Set<String> waiting = new LinkedHashSet<>();
    private long firstAt;
    private long lastShown = Long.MIN_VALUE;

    /** Pictures new to the cache came in. */
    public void arrived(Collection<String> hashes, long now) {
        if (hashes.isEmpty()) {
            return;
        }
        if (waiting.isEmpty()) {
            firstAt = now;
        }
        waiting.addAll(hashes);
    }

    /** Whether new pictures wait to be told: the website's index is worth fetching for their counts. */
    public boolean isWaiting() {
        return !waiting.isEmpty();
    }

    /**
     * The pictures to tell about now, and forgets them; empty when it isn't time yet.
     *
     * @param now the clock, in milliseconds
     */
    public Set<String> due(long now) {
        if (waiting.isEmpty() || now - firstAt < WAIT_MS || (lastShown != Long.MIN_VALUE && now - lastShown < GAP_MS)) {
            return Set.of();
        }
        lastShown = now;
        Set<String> due = Set.copyOf(waiting);
        waiting.clear();
        return due;
    }

    /** Drops what waits, e.g. on leaving the server. */
    public void clear() {
        waiting.clear();
    }

    /**
     * The notice's words, e.g. "6 new map art pictures, 4 for sale here and not on the website yet."
     *
     * @param total the new pictures
     * @param forSale those of them linked to a listed shop's item and not on the website
     */
    public static String text(int total, int forSale) {
        String pictures = total + " new map art " + (total == 1 ? "picture" : "pictures");
        if (forSale == 0) {
            return pictures + ".";
        }
        return pictures + ", " + forSale + " for sale here and not on the website yet.";
    }
}
