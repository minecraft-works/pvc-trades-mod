package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class RouteOptimizerTest {
    private static Position ow(double x, double z) {
        return new Position(x, 64, z, Position.OVERWORLD);
    }

    private static Position nether(double x, double z) {
        return new Position(x, 64, z, Position.NETHER);
    }

    // The website's route-optimizer.test.ts, computeOptimalOrder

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

    /**
     * Orders the website's {@code computeOptimalOrder} gave for seeded random places (ties: grids and shops listed
     * twice; both worlds; with and without an origin), worked out with its source by a throwaway script.
     */
    @Test
    void ordersAsTheWebsiteForItsOwnResults() throws IOException {
        List<String> failures = new ArrayList<>();
        int index = 0;
        for (JsonElement element : vectors()) {
            JsonObject vector = element.getAsJsonObject();
            List<Position> points = new ArrayList<>();
            for (JsonElement point : vector.getAsJsonArray("points")) {
                points.add(position(point));
            }
            JsonElement origin = vector.get("origin");
            List<Integer> expected = new ArrayList<>();
            vector.getAsJsonArray("order").forEach(i -> expected.add(i.getAsInt()));
            List<Integer> order = RouteOptimizer.optimalOrder(points, origin.isJsonNull() ? null : place(origin));
            if (!expected.equals(order)) {
                failures.add(index + ": " + expected + " ≠ " + order);
            }
            index++;
        }
        assertEquals(List.of(), failures);
        assertEquals(240, index);
    }

    private static JsonElement[] vectors() throws IOException {
        try (InputStream in =
                Objects.requireNonNull(RouteOptimizerTest.class.getResourceAsStream("/route/optimizer-vectors.json"))) {
            List<JsonElement> list = new ArrayList<>();
            JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .getAsJsonArray()
                    .forEach(list::add);
            return list.toArray(JsonElement[]::new);
        }
    }

    private static Position position(JsonElement point) {
        var array = point.getAsJsonArray();
        return new Position(
                array.get(0).getAsDouble(),
                64,
                array.get(1).getAsDouble(),
                array.get(2).getAsString());
    }

    private static @Nullable Position place(JsonElement origin) {
        JsonObject json = origin.getAsJsonObject();
        return new Position(
                json.get("x").getAsDouble(),
                0,
                json.get("z").getAsDouble(),
                json.get("world").getAsString());
    }
}
