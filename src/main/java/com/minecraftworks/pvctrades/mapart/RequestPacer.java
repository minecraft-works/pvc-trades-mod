package com.minecraftworks.pvctrades.mapart;

/**
 * Keeps the map art requests ({@code POST /map-art}, {@code /map-art/piece}, {@code /map-art/seen}) under the sync
 * Worker's 30 a minute per account: one every {@link #GAP_MS} at most (24 a minute), and none for a minute after a
 * 429. Every sender of map art asks it first. Used on one thread.
 */
public final class RequestPacer {
    /** Least time between two map art requests. */
    public static final long GAP_MS = 2_500;
    /** How long a 429 stops every map art request. */
    public static final long TOO_MANY_WAIT_MS = 60_000;

    private long next = Long.MIN_VALUE;

    /** Whether a request may go now. */
    public boolean ready(long now) {
        return next == Long.MIN_VALUE || now >= next;
    }

    /** A request went now: the next one waits {@link #GAP_MS}. */
    public void used(long now) {
        next = Math.max(next, now + GAP_MS);
    }

    /** The Worker answered 429: nothing goes for {@link #TOO_MANY_WAIT_MS}. */
    public void tooMany(long now) {
        next = Math.max(next, now + TOO_MANY_WAIT_MS);
    }

    /** When the next request may go; {@link Long#MIN_VALUE} for at once. */
    public long next() {
        return next;
    }
}
