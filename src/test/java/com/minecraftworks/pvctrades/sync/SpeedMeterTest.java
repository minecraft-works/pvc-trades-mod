package com.minecraftworks.pvctrades.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Objects;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;

class SpeedMeterTest {
    private static final double DELTA = 1e-9;

    private final SpeedMeter meter = new SpeedMeter();

    private static Position at(double x, double z) {
        return new Position(x, 64, z, Position.OVERWORLD);
    }

    private double speed() {
        return Objects.requireNonNull(meter.speed());
    }

    /** One place a tick (50 ms) moving {@code perTick} blocks east, from tick {@code from} to {@code to}. */
    private void walk(double perTick, int from, int to) {
        for (int tick = from; tick <= to; tick++) {
            meter.add(at(tick * perTick, 0), tick * 50L);
        }
    }

    @Test
    void unknownUntilAQuarterOfASecondWasSeen() {
        assertNull(meter.speed());
        meter.add(at(0, 0), 0);
        assertNull(meter.speed());
        meter.add(at(1, 0), SpeedMeter.MIN_SPAN_MS - 1);
        assertNull(meter.speed());
        meter.add(at(1, 0), SpeedMeter.MIN_SPAN_MS);

        assertEquals(4, speed(), DELTA);
    }

    @Test
    void theHorizontalPathOfTheLastSecond() {
        // Sprinting: 0.28 blocks a tick is 5.6 blocks a second; climbing doesn't count
        walk(0.28, 0, 40);
        assertEquals(5.6, speed(), DELTA);
        meter.add(new Position(40 * 0.28, 90, 0, Position.OVERWORLD), 41 * 50L);
        assertEquals(0.28 * 19, speed(), DELTA);

        // Stopped for a second: only the last second counts
        for (int tick = 42; tick <= 62; tick++) {
            meter.add(at(40 * 0.28, 0), tick * 50L);
        }
        assertEquals(0, speed(), DELTA);
    }

    @Test
    void goingRoundIsThePathNotTheWayFromStartToEnd() {
        meter.add(at(0, 0), 0);
        meter.add(at(3, 0), 250);
        meter.add(at(3, 3), 500);
        meter.add(at(0, 3), 750);
        meter.add(at(0, 0), 1000);

        assertEquals(12, speed(), DELTA);
    }

    @Test
    void aTeleportOrAnotherWorldStartsOver() {
        walk(1, 0, 20);
        meter.add(at(5_000, 0), 1_050);
        assertNull(meter.speed());
        meter.add(at(5_010, 0), 1_550);
        assertEquals(20, speed(), DELTA);

        meter.add(new Position(5_010, 64, 0, Position.NETHER), 1_600);
        assertNull(meter.speed());
    }

    @Test
    void aJumpOfAHundredAndFiftyBlocksInOneTickIsATeleportNotRocketFlight() {
        // A rocket-boosted elytra: 3 blocks a tick, 60 blocks a second
        walk(3, 0, 20);
        assertEquals(60, speed(), DELTA);
        // /home 150 blocks on
        meter.add(at(60 + 150, 0), 21 * 50L);
        assertNull(meter.speed());
        meter.add(at(60 + 150 + 15, 0), 26 * 50L);
        assertEquals(60, speed(), DELTA);
    }

    @Test
    void neverFasterThanTheProtocolTakesAndTheSameTimeTwiceIsSkipped() {
        // 20 blocks every 50 ms: ticks catching up after lag, each step within 20 blocks in 100 ms
        for (int tick = 0; tick <= 5; tick++) {
            meter.add(at(tick * 20, 0), tick * 50L);
        }
        meter.add(at(999, 0), 250);

        assertEquals(SpeedMeter.MAX_SPEED, speed(), DELTA);
        meter.clear();
        assertNull(meter.speed());
    }
}
