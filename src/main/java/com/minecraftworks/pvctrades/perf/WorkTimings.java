package com.minecraftworks.pvctrades.perf;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * How long the mod's own work takes on the client thread, and what it allocates: each tick's work (sync and route,
 * shop deals, map art) and each frame's HUD elements, as sections that add up to their {@link Group}'s sample. Off by
 * default, when it costs one check a call: the client game test turns it on, and so does {@code -D}{@link #PROPERTY}
 * {@code =true} for a live game (the client logs the {@link #report} then). Used on one thread.
 */
public final class WorkTimings {
    /** The system property that turns the timings on from the start. */
    public static final String PROPERTY = "pvctrades.timings";
    /** Most samples kept of each; later ones are dropped until {@link #reset}. */
    static final int MAX_SAMPLES = 1 << 17;

    private static final double NANOS_PER_MS = 1_000_000.0;
    private static final long NANOS_PER_MILLI = 1_000_000;
    private static final double BYTES_PER_KB = 1024.0;
    private static final double MEDIAN = 0.5;
    private static final double P99 = 0.99;

    /** What the sections add up to: one sample a tick or a frame. */
    public enum Group {
        TICK("tick"),
        FRAME("frame");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** A part of the mod's work. */
    public enum Section {
        SYNC(Group.TICK, "sync and route"),
        DEALS(Group.TICK, "shop deals"),
        MAP_ART(Group.TICK, "map art"),
        ROUTE_HUD(Group.FRAME, "route panel"),
        MARKER_HUD(Group.FRAME, "world markers"),
        MAP_ART_HUD(Group.FRAME, "map art line");

        private final Group group;
        private final String label;

        Section(Group group, String label) {
            this.group = group;
            this.label = label;
        }

        public Group group() {
            return group;
        }

        public String label() {
            return label;
        }
    }

    /** The clock, the thread's allocation counter and the collectors' pauses. */
    public interface Probe {
        long nanos();

        /** Bytes the current thread allocated so far, 0 when the JVM doesn't count them. */
        long allocatedBytes();

        /** Milliseconds the garbage collectors paused the JVM so far (not their concurrent work), 0 when unknown. */
        long pauseMillis();
    }

    /**
     * A sample's spread.
     *
     * @param count how many samples
     * @param p50 the median, nanoseconds or bytes
     * @param p99 the 99th percentile
     * @param max the largest
     * @param total all of them together
     */
    public record Summary(int count, long p50, long p99, long max, long total) {
        static final Summary EMPTY = new Summary(0, 0, 0, 0, 0);
    }

    private final Probe probe;
    private final Map<Section, Samples> sections = new EnumMap<>(Section.class);
    private final Map<Group, GroupSamples> groups = new EnumMap<>(Group.class);
    private boolean enabled;
    /** The collectors' pauses when the section on its way started, ms. */
    private long pausedAt;
    /** The collectors' pauses left out of the sections since the last reset, ns. */
    private long leftOut;

    public WorkTimings(Probe probe) {
        this.probe = probe;
        reset();
    }

    /** Timings with the system's clock and the JVM's allocation counter. */
    public static WorkTimings system() {
        return new WorkTimings(new SystemProbe());
    }

    public void enable() {
        enabled = true;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Forgets every sample and any group on its way. */
    public void reset() {
        leftOut = 0;
        for (Section section : Section.values()) {
            sections.put(section, new Samples());
        }
        for (Group group : Group.values()) {
            groups.put(group, new GroupSamples());
        }
    }

    /**
     * Starts a section of a group's work (the group's first starts the group).
     *
     * @return the time to hand to {@link #stop}; 0 when off
     */
    public long start(Group group) {
        if (!enabled) {
            return 0;
        }
        GroupSamples samples = group(group);
        if (!samples.open) {
            samples.open = true;
            samples.nanos = 0;
            samples.bytesAt = probe.allocatedBytes();
        }
        pausedAt = probe.pauseMillis();
        return probe.nanos();
    }

    /**
     * Ends a section started at {@code started}. A collector's pause in it is left out: it is the JVM's, not the mod's,
     * and one in a sample would make a single slow tick of any work.
     */
    public void stop(Section section, long started) {
        if (!enabled) {
            return;
        }
        long elapsed = probe.nanos() - started;
        long paused = Math.min(elapsed, Math.max(0, probe.pauseMillis() - pausedAt) * NANOS_PER_MILLI);
        leftOut += paused;
        long took = elapsed - paused;
        section(section).add(took);
        group(section.group()).nanos += took;
    }

    /** Ends a group's tick or frame: its sections' time and what was allocated since it started are one sample. */
    public void close(Group group) {
        GroupSamples samples = group(group);
        if (!enabled || !samples.open) {
            return;
        }
        samples.open = false;
        samples.times.add(samples.nanos);
        samples.allocated.add(Math.max(0, probe.allocatedBytes() - samples.bytesAt));
    }

    /** A section's time, nanoseconds. */
    public Summary summary(Section section) {
        return section(section).summary();
    }

    /** A tick's or frame's time, nanoseconds. */
    public Summary summary(Group group) {
        return group(group).times.summary();
    }

    /** What a tick or frame allocated, bytes (from the first section's start to its close, other code in between). */
    public Summary allocated(Group group) {
        return group(group).allocated.summary();
    }

    /** The samples of a group so far. */
    public int count(Group group) {
        return group(group).times.size;
    }

    private Samples section(Section section) {
        return Objects.requireNonNull(sections.get(section));
    }

    private GroupSamples group(Group group) {
        return Objects.requireNonNull(groups.get(group));
    }
    /** Every group and section on a line each: count, p50, p99 and max in ms, and allocations per group. */
    public String report() {
        StringBuilder text = new StringBuilder(String.format(
                Locale.ROOT,
                "PVC Trades work on the client thread (garbage collection pauses left out: %.1f ms):",
                leftOut / NANOS_PER_MS));
        for (Group group : Group.values()) {
            Summary bytes = allocated(group);
            text.append(String.format(
                    Locale.ROOT,
                    "%n  %s: %s, allocated p50 %.1f kB p99 %.1f kB max %.1f kB",
                    group.label(),
                    times(summary(group)),
                    bytes.p50() / BYTES_PER_KB,
                    bytes.p99() / BYTES_PER_KB,
                    bytes.max() / BYTES_PER_KB));
            for (Section section : Section.values()) {
                if (section.group() == group) {
                    text.append(String.format(Locale.ROOT, "%n    %s: %s", section.label(), times(summary(section))));
                }
            }
        }
        return text.toString();
    }

    private static String times(Summary summary) {
        return String.format(
                Locale.ROOT,
                "%d× p50 %.3f ms p99 %.3f ms max %.3f ms",
                summary.count(),
                summary.p50() / NANOS_PER_MS,
                summary.p99() / NANOS_PER_MS,
                summary.max() / NANOS_PER_MS);
    }

    /** A group's samples, and the one on its way. */
    private static final class GroupSamples {
        final Samples times = new Samples();
        final Samples allocated = new Samples();
        boolean open;
        long nanos;
        long bytesAt;
    }

    /** Samples in arrival order, at most {@link #MAX_SAMPLES}. */
    private static final class Samples {
        private long[] values = new long[64];
        private int size;

        void add(long value) {
            if (size == MAX_SAMPLES) {
                return;
            }
            if (size == values.length) {
                values = Arrays.copyOf(values, size * 2);
            }
            values[size++] = value;
        }

        Summary summary() {
            if (size == 0) {
                return Summary.EMPTY;
            }
            long[] sorted = Arrays.copyOf(values, size);
            Arrays.sort(sorted);
            long total = 0;
            for (long value : sorted) {
                total += value;
            }
            return new Summary(size, rank(sorted, MEDIAN), rank(sorted, P99), sorted[size - 1], total);
        }

        /** The nearest-rank percentile. */
        private static long rank(long[] sorted, double percentile) {
            int index = (int) Math.ceil(percentile * sorted.length) - 1;
            return sorted[Math.max(0, index)];
        }
    }

    /** {@link System#nanoTime} and the JVM's count of the thread's allocations (HotSpot's ThreadMXBean). */
    private static final class SystemProbe implements Probe {
        private final com.sun.management.@Nullable ThreadMXBean threads;
        /** The collectors that pause the JVM: ZGC's and Shenandoah's "Cycles" run beside it. */
        private final List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans().stream()
                .filter(collector -> !collector.getName().contains("Cycles"))
                .toList();

        SystemProbe() {
            ThreadMXBean bean = ManagementFactory.getThreadMXBean();
            threads = bean instanceof com.sun.management.ThreadMXBean counting
                            && counting.isThreadAllocatedMemorySupported()
                    ? counting
                    : null;
        }

        @Override
        public long nanos() {
            return System.nanoTime();
        }

        @Override
        public long allocatedBytes() {
            com.sun.management.ThreadMXBean counting = threads;
            return counting == null ? 0 : Math.max(0, counting.getCurrentThreadAllocatedBytes());
        }

        @Override
        public long pauseMillis() {
            long paused = 0;
            for (GarbageCollectorMXBean collector : collectors) {
                paused += Math.max(0, collector.getCollectionTime());
            }
            return paused;
        }
    }
}
