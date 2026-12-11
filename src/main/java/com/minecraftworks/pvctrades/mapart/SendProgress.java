package com.minecraftworks.pvctrades.mapart;

/**
 * How sending map art goes, for the list's header: a batch starts when the send queue gets work and ends when it is
 * empty again. Its total is what was sent so far plus what waits, so it grows when more comes in the middle; jobs
 * that turn out to need no request drop out of it. Used on one thread.
 */
public final class SendProgress {
    private static final long SECOND = 1_000;
    private static final long MINUTE = 60;
    private static final long FIVE = 5;
    private static final long TEN = 10;

    /** What the header shows. */
    public enum Kind {
        /** No batch: everything collected was sent (or nothing could be). */
        IDLE,
        /** Sending, one request every {@link RequestPacer#GAP_MS}. */
        SENDING,
        /** The Worker said 429: every map art request waits. */
        WAITING,
        /** Work waits but the game can't send (not paired, or off the trade server). */
        PAUSED
    }

    /**
     * The header's state; equal views show the same, so the text is only made again when it changes.
     *
     * @param done sent or failed in this batch
     * @param total done plus what waits
     * @param etaMs about how long the rest takes (whole seconds)
     * @param waitMs how long the rate limit still holds (whole seconds)
     */
    public record View(Kind kind, int done, int total, long etaMs, long waitMs) {
        public static final View IDLE = new View(Kind.IDLE, 0, 0, 0, 0);

        /** Whether a batch goes (its bar is drawn). */
        public boolean active() {
            return kind != Kind.IDLE;
        }

        /** How far the batch is, 0–1. */
        public float fraction() {
            return total == 0 ? 1 : (float) done / total;
        }

        /**
         * The words: "Sending 12 / 40 · ~1 min", "Sending 12 / 40 · waiting (rate limit) 0:42",
         * "Sending 12 / 40 · paused", "All sent".
         */
        public String text() {
            String counts = "Sending " + done + " / " + total + " · ";
            return switch (kind) {
                case SENDING -> counts + eta(etaMs);
                case WAITING -> counts + "waiting (rate limit) " + clock(waitMs);
                case PAUSED -> counts + "paused";
                case IDLE -> "All sent";
            };
        }
    }

    private boolean active;
    private int done;

    /**
     * Follows the queue: a batch starts when it gets work and ends when it is empty.
     *
     * @param waiting the jobs the queue holds, the one on its way included
     */
    public void update(int waiting) {
        if (waiting > 0 && !active) {
            active = true;
            done = 0;
        } else if (waiting == 0) {
            active = false;
        }
    }

    /** A request of this batch was answered (published, waiting for review, or failed). */
    public void answered() {
        done++;
    }

    /**
     * What to show now.
     *
     * @param waiting the jobs the queue holds
     * @param pacerNext when the next map art request may go ({@link RequestPacer#next()})
     * @param paused whether the game can't send now
     */
    public View view(int waiting, long pacerNext, boolean paused, long now) {
        if (!active || waiting == 0) {
            return View.IDLE;
        }
        long wait = pacerNext == Long.MIN_VALUE ? 0 : Math.max(0, pacerNext - now);
        Kind kind = paused ? Kind.PAUSED : wait > RequestPacer.GAP_MS ? Kind.WAITING : Kind.SENDING;
        long eta = seconds(waiting * RequestPacer.GAP_MS + (kind == Kind.WAITING ? wait : 0));
        return new View(kind, done, done + waiting, eta, kind == Kind.WAITING ? seconds(wait) : 0);
    }

    /** Rounded up to whole seconds, in milliseconds. */
    private static long seconds(long ms) {
        return (ms + SECOND - 1) / SECOND * SECOND;
    }

    /** e.g. "~15 s", "~1 min", "~42 min", "~1 h 5 min" */
    static String eta(long ms) {
        long seconds = (ms + SECOND - 1) / SECOND;
        if (seconds < MINUTE) {
            return "~" + Math.max(FIVE, (seconds + FIVE - 1) / FIVE * FIVE) + " s";
        }
        long minutes = Math.round((double) seconds / MINUTE);
        if (minutes < MINUTE) {
            return "~" + minutes + " min";
        }
        return "~" + minutes / MINUTE + " h" + (minutes % MINUTE == 0 ? "" : " " + minutes % MINUTE + " min");
    }

    /** e.g. "0:42", "1:00" */
    static String clock(long ms) {
        long seconds = (ms + SECOND - 1) / SECOND;
        long rest = seconds % MINUTE;
        return seconds / MINUTE + ":" + (rest < TEN ? "0" : "") + rest;
    }
}
