package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class RouteLogTest {
    /** The example cart entry: 2× Elytra from Ann at 100, 64, 200 in the overworld. */
    private static final Stop ELYTRA =
            Stop.fromCart("elytra", Examples.json("value-cart").get("v"));

    @Test
    void saysWhyTheNextStopChangedAndWhereEverythingIs() {
        Position player = new Position(103.7, 70.2, 196.1, Position.OVERWORLD);
        RoutePlan plan = new RoutePlan(List.of("a"), 42, RoutePlan.Mode.DYNAMIC, 1);

        assertEquals(
                "next stop changed (move re-plan) at 103,70,196 overworld: none → 2× Elytra from Ann at 100,64,200"
                        + " overworld 5 m · 50 open, dynamic, 1 fixed, plan at 42",
                RouteLog.firstChanged("move re-plan", player, null, ELYTRA, 50, plan));
        assertEquals("route empty (no player), was 1 stop", RouteLog.emptied("no player", 1));
        assertEquals(
                "ticked off 2× Elytra from Ann at 100,64,200 overworld 5 m: player at 103.7,70.2,196.1 overworld,"
                        + " 5.4 blocks away, 6.2 down, after 5.0 s there",
                RouteLog.tickedOff(ELYTRA, player, 5_000));
    }

    @Test
    void writesAtMostThirtyLinesAMinuteAndSaysHowManyWereLeftOut() {
        RouteLog log = new RouteLog();
        for (int i = 0; i < RouteLog.MAX_LINES; i++) {
            assertEquals("[pvctrades] route: line", log.take("line", 1_000 + i));
        }
        assertNull(log.take("line", 2_000));
        assertNull(log.take("line", 60_999));

        assertEquals(
                "[pvctrades] route: next (2 earlier lines left out)", log.take("next", 1_000 + RouteLog.WINDOW_MS));
        assertEquals("[pvctrades] route: after", log.take("after", 1_001 + RouteLog.WINDOW_MS));
    }
}
