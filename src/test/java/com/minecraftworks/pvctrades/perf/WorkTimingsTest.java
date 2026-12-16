package com.minecraftworks.pvctrades.perf;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WorkTimingsTest {
    /** A clock and allocation counter the test moves by hand. */
    private static final class FakeProbe implements WorkTimings.Probe {
        long nanos;
        long bytes;
        long pausedMs;

        @Override
        public long nanos() {
            return nanos;
        }

        @Override
        public long allocatedBytes() {
            return bytes;
        }

        @Override
        public long pauseMillis() {
            return pausedMs;
        }
    }

    private final FakeProbe probe = new FakeProbe();
    private final WorkTimings timings = new WorkTimings(probe);

    @Test
    void recordsNothingWhileOff() {
        long started = timings.start(WorkTimings.Group.TICK);
        probe.nanos += 500;
        timings.stop(WorkTimings.Section.SYNC, started);
        timings.close(WorkTimings.Group.TICK);

        assertEquals(0, started);
        assertFalse(timings.isEnabled());
        assertEquals(0, timings.count(WorkTimings.Group.TICK));
        assertEquals(0, timings.summary(WorkTimings.Section.SYNC).count());
    }

    @Test
    void addsATicksSectionsAndItsAllocations() {
        timings.enable();
        tick(100, 200, 300, 4096);
        tick(50, 50, 50, 1024);

        assertEquals(2, timings.count(WorkTimings.Group.TICK));
        assertEquals(new WorkTimings.Summary(2, 150, 600, 600, 750), timings.summary(WorkTimings.Group.TICK));
        assertEquals(new WorkTimings.Summary(2, 50, 100, 100, 150), timings.summary(WorkTimings.Section.SYNC));
        assertEquals(new WorkTimings.Summary(2, 1024, 4096, 4096, 5120), timings.allocated(WorkTimings.Group.TICK));
        assertEquals(0, timings.count(WorkTimings.Group.FRAME));
    }

    @Test
    void aCollectorsPauseInASectionIsLeftOut() {
        timings.enable();
        probe.pausedMs = 40;
        long started = timings.start(WorkTimings.Group.TICK);
        probe.nanos += 7_000_000;
        probe.pausedMs += 5;
        timings.stop(WorkTimings.Section.MAP_ART, started);
        started = timings.start(WorkTimings.Group.TICK);
        // Counted in whole milliseconds: never more than the section took
        probe.nanos += 300_000;
        probe.pausedMs += 1;
        timings.stop(WorkTimings.Section.SYNC, started);
        timings.close(WorkTimings.Group.TICK);

        assertEquals(2_000_000, timings.summary(WorkTimings.Section.MAP_ART).max());
        assertEquals(0, timings.summary(WorkTimings.Section.SYNC).max());
        assertEquals(2_000_000, timings.summary(WorkTimings.Group.TICK).max());
        assertTrue(timings.report().contains("garbage collection pauses left out: 5.3 ms"), timings.report());
    }

    @Test
    void percentilesAreNearestRank() {
        timings.enable();
        for (int took = 1; took <= 200; took++) {
            long started = timings.start(WorkTimings.Group.FRAME);
            probe.nanos += took;
            timings.stop(WorkTimings.Section.MARKER_HUD, started);
            timings.close(WorkTimings.Group.FRAME);
        }

        WorkTimings.Summary frames = timings.summary(WorkTimings.Group.FRAME);
        assertEquals(100, frames.p50());
        assertEquals(198, frames.p99());
        assertEquals(200, frames.max());
    }

    @Test
    void closingAGroupNotStartedRecordsNothing() {
        timings.enable();
        timings.close(WorkTimings.Group.FRAME);

        assertEquals(0, timings.count(WorkTimings.Group.FRAME));
    }

    @Test
    void resetForgetsTheSamplesAndAGroupOnItsWay() {
        timings.enable();
        tick(10, 10, 10, 0);
        long started = timings.start(WorkTimings.Group.TICK);
        probe.nanos += 10;
        timings.stop(WorkTimings.Section.DEALS, started);

        timings.reset();
        timings.close(WorkTimings.Group.TICK);

        assertEquals(0, timings.count(WorkTimings.Group.TICK));
        assertEquals(WorkTimings.Summary.EMPTY, timings.summary(WorkTimings.Section.DEALS));
    }

    @Test
    void keepsAtMostMaxSamples() {
        timings.enable();
        for (int i = 0; i < WorkTimings.MAX_SAMPLES + 10; i++) {
            long started = timings.start(WorkTimings.Group.FRAME);
            timings.stop(WorkTimings.Section.ROUTE_HUD, started);
            timings.close(WorkTimings.Group.FRAME);
        }

        assertEquals(WorkTimings.MAX_SAMPLES, timings.count(WorkTimings.Group.FRAME));
    }

    @Test
    void reportListsEveryGroupAndSectionInMilliseconds() {
        timings.enable();
        tick(1_500_000, 0, 0, 2048);

        String report = timings.report();

        assertTrue(report.contains("tick: 1× p50 1.500 ms p99 1.500 ms max 1.500 ms, allocated p50 2.0 kB"), report);
        assertTrue(report.contains("sync and route: 1× p50 1.500 ms"), report);
        assertTrue(report.contains("frame: 0× p50 0.000 ms"), report);
        assertTrue(report.contains("map art line: 0×"), report);
    }

    @Test
    void theSystemProbeMeasuresThisThread() {
        WorkTimings system = WorkTimings.system();
        system.enable();
        long started = system.start(WorkTimings.Group.TICK);
        byte[] garbage = new byte[64 * 1024];
        system.stop(WorkTimings.Section.MAP_ART, started);
        system.close(WorkTimings.Group.TICK);

        assertEquals(64 * 1024, garbage.length);
        assertTrue(system.summary(WorkTimings.Group.TICK).max() >= 0);
        assertTrue(system.allocated(WorkTimings.Group.TICK).max() >= 64 * 1024);
    }

    /** One tick whose three sections take these nanoseconds and that allocates {@code bytes}. */
    private void tick(long sync, long deals, long mapArt, long bytes) {
        long started = timings.start(WorkTimings.Group.TICK);
        probe.nanos += sync;
        timings.stop(WorkTimings.Section.SYNC, started);
        started = timings.start(WorkTimings.Group.TICK);
        probe.nanos += deals;
        timings.stop(WorkTimings.Section.DEALS, started);
        started = timings.start(WorkTimings.Group.TICK);
        probe.nanos += mapArt;
        probe.bytes += bytes;
        timings.stop(WorkTimings.Section.MAP_ART, started);
        timings.close(WorkTimings.Group.TICK);
    }
}
