package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class ArrivalTimerTest {
    /** The example cart entry: a shop at 100, 64, 200 in the overworld. */
    private static final Stop SHOP =
            Stop.fromCart("elytra", Examples.json("value-cart").get("v"));

    private static final Position THERE = new Position(102, 65, 201, Position.OVERWORLD);
    private static final Position AWAY = new Position(120, 64, 200, Position.OVERWORLD);

    private final ArrivalTimer timer = new ArrivalTimer();

    private List<String> update(Position player, long now) {
        return update(player, Set.of(), now);
    }

    private List<String> update(Position player, Set<String> collected, long now) {
        return timer.update(List.of(SHOP), collected, player, now).stream()
                .map(Stop::key)
                .toList();
    }

    @Test
    void reachesAStopAfterFiveSecondsWithinFourBlocks() {
        assertEquals(List.of(), update(THERE, 1_000));
        assertEquals(5_000, timer.remaining("elytra", 1_000));
        assertEquals(List.of(), update(THERE, 5_900));
        assertEquals(100, timer.remaining("elytra", 5_900));
        assertEquals(4_900, timer.dwell("elytra", 5_900));
        assertEquals(List.of("elytra"), update(THERE, 6_000));
        // Once a visit
        assertEquals(List.of(), update(THERE, 20_000));
        assertEquals(-1, timer.remaining("elytra", 20_000));
    }

    @Test
    void leavingStartsTheTimeOver() {
        update(THERE, 0);
        update(THERE, 3_000);
        update(AWAY, 3_100);
        assertEquals(-1, timer.remaining("elytra", 3_100));
        assertEquals(-1, timer.dwell("elytra", 3_100));
        update(THERE, 4_000);

        assertEquals(List.of(), update(THERE, 8_900));
        assertEquals(List.of("elytra"), update(THERE, 9_000));
    }

    @Test
    void neverReachesAStopFourAndAHalfBlocksAwayOrFiveBlocksHigher() {
        for (Position near : List.of(
                new Position(104.5, 64, 200, Position.OVERWORLD),
                new Position(100, 69, 200, Position.OVERWORLD),
                new Position(100, 64, 200, Position.NETHER))) {
            ArrivalTimer fresh = new ArrivalTimer();
            fresh.update(List.of(SHOP), Set.of(), near, 0);
            assertEquals(List.of(), fresh.update(List.of(SHOP), Set.of(), near, 60_000));
        }
    }

    @Test
    void aStopUntickedWhileThePlayerIsThereStaysOpenUntilTheyHaveBeenAway() {
        update(THERE, Set.of("elytra"), 0);
        // Unticked on the website two seconds into the visit: never reached by standing on
        update(THERE, Set.of("elytra"), 2_000);
        assertEquals(List.of(), update(THERE, 2_100));
        assertEquals(-1, timer.remaining("elytra", 2_100));
        assertEquals(List.of(), update(THERE, 30_000));

        // Away once, then the five seconds again
        update(AWAY, 31_000);
        update(THERE, 32_000);
        assertEquals(List.of(), update(THERE, 36_900));
        assertEquals(List.of("elytra"), update(THERE, 37_000));
    }

    @Test
    void aStopUntickedWhileThePlayerIsAwayIsReachedAsUsual() {
        update(AWAY, Set.of("elytra"), 0);
        update(AWAY, 1_000);
        update(THERE, 2_000);

        assertEquals(List.of("elytra"), update(THERE, 7_000));
    }

    @Test
    void aStopCollectedOrUntickedDuringTheVisitStaysAsItIsUntilThePlayerComesBack() {
        update(THERE, 0);
        // Collected elsewhere when the time is up: nothing to tick, and unticking it later doesn't tick it again
        assertEquals(List.of(), update(THERE, Set.of("elytra"), 5_000));
        assertEquals(List.of(), update(THERE, 10_000));

        update(AWAY, 11_000);
        update(THERE, 12_000);
        assertEquals(List.of("elytra"), update(THERE, 17_000));

        timer.clear();
        assertEquals(-1, timer.remaining("elytra", 17_000));
    }
}
