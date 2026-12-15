package com.minecraftworks.pvctrades.sync;

import java.util.ArrayDeque;
import java.util.Iterator;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * The player's horizontal speed in blocks a second, averaged over about the last {@link #WINDOW_MS}: the path walked
 * between the places of the last second over the time it took (the {@code speed} of a {@code presence}). A world change
 * starts it over, and so does a jump faster than {@link #MAX_SPEED} (a teleport is not travel). Blocks of the world the
 * player is in: a Nether block is one block. Not thread-safe: use it from the client thread.
 */
public final class SpeedMeter {
    /** The time the speed is averaged over. */
    static final long WINDOW_MS = 1_000;
    /** The shortest time a speed is told from: one tick's step is too uneven. */
    static final long MIN_SPAN_MS = 250;
    /** The highest speed the protocol takes; faster is a teleport. */
    public static final double MAX_SPEED = 200;
    /**
     * The shortest time a step is judged over, so that ticks that come close together (catching up after lag) don't
     * make a step look like a teleport: 20 blocks in it, while a rocket-boosted elytra flies about 3 a tick.
     */
    static final long MIN_STEP_MS = 100;

    private static final double MS_PER_SECOND = 1_000;

    private record Sample(double x, double z, long at) {}

    private final ArrayDeque<Sample> samples = new ArrayDeque<>();
    private @Nullable String world;

    /**
     * Adds where the player is now.
     *
     * @param now the client's clock, in milliseconds
     */
    public void add(Position place, long now) {
        Sample last = samples.peekLast();
        if (!place.world().equals(world)) {
            samples.clear();
            world = place.world();
            last = null;
        }
        if (last != null) {
            long elapsed = now - last.at();
            if (elapsed <= 0) {
                return;
            }
            double step = Math.hypot(place.x() - last.x(), place.z() - last.z());
            // Over the real time between the places: a /home or /warp of a few dozen blocks is no travel
            if (step > MAX_SPEED * Math.max(elapsed, MIN_STEP_MS) / MS_PER_SECOND) {
                samples.clear();
            }
        }
        samples.addLast(new Sample(place.x(), place.z(), now));
        // Keep one place at or before the window's start, so the average spans the whole window
        while (samples.size() > 2) {
            Iterator<Sample> oldest = samples.iterator();
            oldest.next();
            if (oldest.next().at() > now - WINDOW_MS) {
                break;
            }
            samples.removeFirst();
        }
    }

    /** The speed in blocks a second, from 0 to {@link #MAX_SPEED}; {@code null} until it has places enough apart. */
    public @Nullable Double speed() {
        Sample first = samples.peekFirst();
        Sample last = samples.peekLast();
        if (first == null || last == null || last.at() - first.at() < MIN_SPAN_MS) {
            return null;
        }
        double path = 0;
        Sample previous = first;
        for (Sample sample : samples) {
            path += Math.hypot(sample.x() - previous.x(), sample.z() - previous.z());
            previous = sample;
        }
        return Math.min(MAX_SPEED, path * MS_PER_SECOND / (last.at() - first.at()));
    }

    /** Forgets every place, e.g. when the player leaves the server. */
    public void clear() {
        samples.clear();
        world = null;
    }
}
