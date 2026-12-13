package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class LiveRouteTest {
    private final LiveRoute live = new LiveRoute();
    private final Map<String, JsonElement> cart = new LinkedHashMap<>();

    private static JsonElement shop(double x) {
        JsonObject value = Examples.json("value-cart").getAsJsonObject("v").deepCopy();
        value.getAsJsonObject("t").addProperty("x", x);
        value.getAsJsonObject("t").addProperty("z", 0);
        return value;
    }

    private static Position at(double x, double z) {
        return new Position(x, 64, z, Position.OVERWORLD);
    }

    private List<String> update(Position player) {
        return live.update(cart, RoutePlan.NONE, Set.of(), player).stream()
                .map(Stop::key)
                .toList();
    }

    @Test
    void plansAgainOnlyAfterMovingMoreThanTenBlocksSinceTheLastPlan() {
        cart.put("west", shop(-100));
        cart.put("east", shop(100));

        assertEquals(List.of("west", "east"), update(at(-1, 0)));
        assertEquals(LiveRoute.Reason.FIRST, live.replanned());
        List<Stop> planned = live.stops();
        // Nine blocks at a time: each step is short, but the second is more than ten from where it was planned
        assertSame(planned, live.update(cart, RoutePlan.NONE, Set.of(), at(8, 0)));
        assertNull(live.replanned());
        assertEquals(List.of("east", "west"), update(at(17, 0)));
        assertEquals(LiveRoute.Reason.MOVED, live.replanned());
        assertEquals(List.of("east", "west"), update(at(17, 10)));
    }

    @Test
    void plansAgainWhenTheWorldTheCartTheProgressOrThePlanChanges() {
        cart.put("west", shop(-100));
        cart.put("east", shop(100));
        assertEquals(List.of("east", "west"), update(at(1, 0)));

        // In the Nether at once, though the coordinates barely moved
        assertEquals(List.of("west", "east"), update(new Position(-1, 64, 0, Position.NETHER)));
        assertEquals(LiveRoute.Reason.WORLD, live.replanned());

        cart.put("near", shop(-20));
        assertEquals(List.of("near", "west", "east"), update(new Position(-1, 64, 0, Position.NETHER)));
        assertEquals(LiveRoute.Reason.CART, live.replanned());
        assertEquals(
                List.of("west", "east"),
                live.update(cart, RoutePlan.NONE, Set.of("near"), new Position(-1, 64, 0, Position.NETHER)).stream()
                        .map(Stop::key)
                        .toList());
        assertEquals(LiveRoute.Reason.PROGRESS, live.replanned());
        RoutePlan fixed = new RoutePlan(List.of("east"), 2, RoutePlan.Mode.DYNAMIC, 1);
        assertEquals(
                List.of("east", "west"),
                live.update(cart, fixed, Set.of("near"), new Position(-1, 64, 0, Position.NETHER)).stream()
                        .map(Stop::key)
                        .toList());
        assertEquals(LiveRoute.Reason.PLAN, live.replanned());

        live.clear();
        assertEquals(List.of(), live.stops());
        assertNull(live.replanned());
    }
}
