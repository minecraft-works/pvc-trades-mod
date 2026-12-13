package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;

/**
 * The route's order is the website's: the web repository's route vectors ({@code docs/contracts}, ADR-051 there) hold
 * inputs with the order its code gives for them, and the mod's ports give the same.
 */
class RouteVectorsTest {
    @Test
    void theShortestOrderIsTheWebsites() {
        assertSameOrders("route-vectors.json", vector -> {
            JsonElement origin = vector.get("origin");
            return RouteOptimizer.optimalOrder(
                    points(vector), origin.isJsonNull() ? null : origin(origin.getAsJsonObject()));
        });
    }

    @Test
    void aDynamicRoutesOrderIsTheWebsites() {
        assertSameOrders("cart-order-vectors.json", vector -> {
            JsonElement origin = vector.get("origin");
            return CartOrder.order(items(vector), origin.isJsonNull() ? null : origin(origin.getAsJsonObject()));
        });
    }

    @Test
    void aStaticRoutesOrderIsTheWebsites() {
        assertSameOrders("static-route-vectors.json", vector -> {
            List<String> saved = new ArrayList<>();
            // An index past the points is a trade no longer in the cart
            vector.getAsJsonArray("saved").forEach(index -> saved.add(key(index.getAsInt())));
            return StaticRoute.order(items(vector), saved);
        });
    }

    private static void assertSameOrders(String file, Function<JsonObject, List<Integer>> order) {
        JsonArray vectors = Contracts.vectors(file);
        List<String> failures = new ArrayList<>();
        for (int index = 0; index < vectors.size(); index++) {
            JsonObject vector = vectors.get(index).getAsJsonObject();
            List<Integer> expected = new ArrayList<>();
            vector.getAsJsonArray("order").forEach(i -> expected.add(i.getAsInt()));
            List<Integer> actual = order.apply(vector);
            if (!expected.equals(actual)) {
                failures.add(index + ": " + expected + " ≠ " + actual);
            }
        }
        assertEquals(List.of(), failures, file);
        assertTrue(vectors.size() > 1, file + " has no vectors");
    }

    private static List<Position> points(JsonObject vector) {
        List<Position> points = new ArrayList<>();
        for (JsonElement point : vector.getAsJsonArray("points")) {
            JsonArray array = point.getAsJsonArray();
            points.add(new Position(
                    array.get(0).getAsDouble(),
                    64,
                    array.get(1).getAsDouble(),
                    array.get(2).getAsString()));
        }
        return points;
    }

    /** The points as items whose value is their index, keyed by it, with their steps. */
    private static List<RouteItem<Integer>> items(JsonObject vector) {
        List<Position> points = points(vector);
        JsonArray steps = vector.getAsJsonArray("steps");
        List<RouteItem<Integer>> items = new ArrayList<>();
        for (int index = 0; index < points.size(); index++) {
            JsonElement step = steps.get(index);
            Integer value = step.isJsonNull() ? null : step.getAsInt();
            items.add(new RouteItem<>(index, key(index), points.get(index), value));
        }
        return items;
    }

    private static String key(int index) {
        return "point " + index;
    }

    private static Position origin(JsonObject json) {
        return new Position(
                json.get("x").getAsDouble(),
                0,
                json.get("z").getAsDouble(),
                json.get("world").getAsString());
    }
}
