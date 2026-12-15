package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class RouteOptimizerTest {
    private static Position ow(double x, double z) {
        return new Position(x, 64, z, Position.OVERWORLD);
    }

    private static Position nether(double x, double z) {
        return new Position(x, 64, z, Position.NETHER);
    }

    // The website's route-optimizer.test.ts, computeOptimalOrder; its orders for many more: RouteVectorsTest

    @Test
    void anEmptyListAndOnePlace() {
        assertEquals(List.of(), RouteOptimizer.optimalOrder(List.of(), null));
        assertEquals(List.of(0), RouteOptimizer.optimalOrder(List.of(ow(100, 100)), null));
    }

    @Test
    void placesInALineFromTheOrigin() {
        List<Position> points = List.of(ow(200, 0), ow(100, 0), ow(50, 0));

        assertEquals(List.of(2, 1, 0), RouteOptimizer.optimalOrder(points, null));
        assertEquals(List.of(0, 1, 2), RouteOptimizer.optimalOrder(points, ow(200, 0)));
    }

    @Test
    void anOriginInTheNetherIsEightTimesFarther() {
        assertEquals(List.of(1, 0), RouteOptimizer.optimalOrder(List.of(ow(100, 0), ow(750, 0)), nether(100, 0)));
        assertEquals(List.of(0, 1), RouteOptimizer.optimalOrder(List.of(ow(100, 0), nether(50, 0)), ow(0, 0)));
        // A tie (800 both): the earlier place wins
        assertEquals(List.of(0, 1), RouteOptimizer.optimalOrder(List.of(ow(800, 0), nether(100, 0)), null));
    }

    @Test
    void twoOptUncrossesThePathAfterTheNearestStop() {
        // Nearest neighbour zigzags 1, 10, -11, -50, 40: 2-opt goes out to 40 after the first stop and comes back
        List<Position> points = List.of(ow(1, 0), ow(10, 0), ow(-11, 0), ow(40, 0), ow(-50, 0));

        assertEquals(List.of(0, 3, 1, 2, 4), RouteOptimizer.optimalOrder(points, null));
        // Already the shortest: unchanged
        assertEquals(
                List.of(4, 0, 1, 2, 3),
                RouteOptimizer.optimalOrder(
                        List.of(ow(100, 0), ow(0, 100), ow(-100, 0), ow(0, -100), ow(50, 50)), null));
    }

    @Test
    void theNearestStopStaysFirstWhereAShorterRouteWouldStartElsewhere() {
        // The website's test: visiting the stop 20 blocks away later makes the whole route shorter (the old planner
        // gave 2, 1, 0, 3), but a player standing near it must not be sent 117 blocks away first (ADR-050)
        List<Position> points = List.of(ow(-20, 0), ow(-10, 50), ow(-100, 60), ow(60, -100));

        assertEquals(List.of(0, 1, 2, 3), RouteOptimizer.optimalOrder(points, ow(0, 0)));
        // Nearest neighbour zigzags 10, -11, -50, 40; with the first stop kept, that is the shortest left
        assertEquals(
                List.of(0, 1, 3, 2),
                RouteOptimizer.optimalOrder(List.of(ow(10, 0), ow(-11, 0), ow(40, 0), ow(-50, 0)), null));
    }

    @Test
    void measuresAsTheWebsiteDoes() {
        assertEquals(5, RouteOptimizer.distance(ow(0, 0), new Position(3, 900, 4, Position.END)));
        assertEquals(80, RouteOptimizer.distance(nether(10, 0), ow(0, 0)));
        // V8's Math.hypot to the last bit, where the plain square root rounds otherwise
        assertEquals(0x404a3c09740639b2L, Double.doubleToLongBits(RouteOptimizer.hypot(7, 52)));
        assertEquals(0x4056d13492263987L, Double.doubleToLongBits(RouteOptimizer.hypot(-7, 91)));
        assertEquals(0x405a0f0f54ad170eL, Double.doubleToLongBits(RouteOptimizer.hypot(7, -104)));
        assertEquals(0, RouteOptimizer.hypot(0, -0.0));
    }
}
