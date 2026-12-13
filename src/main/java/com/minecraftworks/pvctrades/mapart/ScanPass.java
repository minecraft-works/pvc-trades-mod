package com.minecraftworks.pvctrades.mapart;

import java.util.List;

/**
 * A look at many things spread over ticks, so no tick does all the work: a pass starts at most every {@link #every}
 * ticks (or as soon as the one before ends, when that took longer) and takes at most {@link #budget} of its things
 * a tick. Used on one thread.
 *
 * @param <T> what is looked at
 */
public final class ScanPass<T> {
    private final int every;
    private final int budget;
    private List<T> items = List.of();
    private int next;
    private boolean running;
    /** Ticks since the last pass started. */
    private int ticks;

    /**
     * @param every ticks from a pass's start to the next one's
     * @param budget the most things taken a tick
     */
    public ScanPass(int every, int budget) {
        this.every = every;
        this.budget = budget;
    }

    /** Counts a tick: whether a pass is due now (none running, and {@link #every} ticks since the last started). */
    public boolean tick() {
        ticks++;
        return !running && ticks >= every;
    }

    /** Starts a pass over these things (no copy: the caller hands its own list over). */
    public void start(List<T> things) {
        items = things;
        next = 0;
        running = true;
        ticks = 0;
    }

    /** Whether a pass is on its way. */
    public boolean isRunning() {
        return running;
    }

    /** The things to look at this tick, at most {@link #budget}; empty when no pass runs. */
    public List<T> take() {
        if (!running) {
            return List.of();
        }
        int end = Math.min(items.size(), next + budget);
        List<T> now = items.subList(next, end);
        next = end;
        return now;
    }

    /** Whether the pass took its last things: true once, then it no longer runs. */
    public boolean finished() {
        if (!running || next < items.size()) {
            return false;
        }
        running = false;
        items = List.of();
        return true;
    }

    /** Stops the pass on its way (the world changed): the next starts when due. */
    public void cancel() {
        running = false;
        items = List.of();
    }
}
