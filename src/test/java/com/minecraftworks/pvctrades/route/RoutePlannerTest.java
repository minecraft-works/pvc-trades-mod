package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class RoutePlannerTest {
    private static final Position SPAWN = new Position(0, 64, 0, Position.OVERWORLD);
    private static final String ELYTRA = "100,64,200,overworld,Elytra,Diamond|1:32";

    /** The example cart entry, moved and renamed. */
    private static JsonObject cartValue(int quantity, double x, double z, String world, String result) {
        JsonObject value = Examples.json("value-cart").getAsJsonObject("v").deepCopy();
        value.addProperty("q", quantity);
        JsonObject trade = value.getAsJsonObject("t");
        trade.addProperty("x", x);
        trade.addProperty("z", z);
        trade.addProperty("world", world);
        trade.addProperty("result", result);
        return value;
    }

    private static Map<String, JsonElement> exampleCart() {
        Map<String, JsonElement> cart = new LinkedHashMap<>();
        JsonObject entry = Examples.json("value-cart");
        cart.put(entry.get("k").getAsString(), entry.get("v"));
        return cart;
    }

    private static JsonElement plan(String... keys) {
        JsonObject plan = new JsonObject();
        plan.add("order", JsonParser.parseString(new com.google.gson.Gson().toJson(keys)));
        plan.addProperty("at", 1);
        return plan;
    }

    private static List<String> keys(List<Stop> stops) {
        return stops.stream().map(Stop::key).toList();
    }

    @Test
    void readsTheExampleCartEntry() {
        Stop stop = Stop.fromCart(ELYTRA, Examples.json("value-cart").get("v"));
        assertEquals(2, stop.quantity());
        assertEquals(new Position(100, 64, 200, Position.OVERWORLD), stop.place());
        assertEquals(List.of(new Stop.Cost("Diamond", 32)), stop.costs());
        assertEquals("Ann", stop.seller());
        assertNull(Stop.fromCart("bad", JsonParser.parseString("{\"q\":1}")));
    }

    @Test
    void followsThePublishedRouteAndSkipsStaleKeys() {
        Map<String, JsonElement> cart = exampleCart();
        cart.put("b", cartValue(1, 10, 10, Position.OVERWORLD, "Bread"));
        JsonElement route = Examples.json("value-route").get("v").deepCopy();
        route.getAsJsonObject().getAsJsonArray("order").add("b");

        // The example route also names a Nether trade that is not in the cart
        assertEquals(List.of(ELYTRA, "b"), keys(RoutePlanner.openStops(cart, route, Set.of(), SPAWN)));
    }

    @Test
    void leavesOutCollectedStopsAndTradesBoughtZeroTimes() {
        Map<String, JsonElement> cart = exampleCart();
        cart.put("zero", cartValue(0, 5, 5, Position.OVERWORLD, "Dirt"));
        cart.put("done", cartValue(1, 6, 6, Position.OVERWORLD, "Sand"));

        List<Stop> open = RoutePlanner.openStops(cart, plan(ELYTRA, "zero", "done"), Set.of("done"), SPAWN);

        assertEquals(List.of(ELYTRA), keys(open));
    }

    @Test
    void ordersNearestFirstWhenTheRouteLacksACartTrade() {
        Map<String, JsonElement> cart = exampleCart();
        // 20 Nether blocks are 160 overworld blocks: nearer than the Elytra (about 224), farther than the bread
        cart.put("nether", cartValue(1, 20, 0, Position.NETHER, "Quartz"));
        cart.put("near", cartValue(1, 30, 0, Position.OVERWORLD, "Bread"));

        List<Stop> open = RoutePlanner.openStops(cart, plan(ELYTRA, "nether"), Set.of(), SPAWN);

        assertEquals(List.of("near", "nether", ELYTRA), keys(open));
        assertEquals(List.of("near", "nether", ELYTRA), keys(RoutePlanner.openStops(cart, null, Set.of(), SPAWN)));
    }

    @Test
    void arrivesWithinEightBlocksBothWaysInTheSameWorld() {
        Stop stop = Stop.fromCart(ELYTRA, Examples.json("value-cart").get("v"));
        assertTrue(RoutePlanner.hasArrived(stop, new Position(105, 70, 204, Position.OVERWORLD)));
        assertFalse(RoutePlanner.hasArrived(stop, new Position(108, 64, 200, Position.OVERWORLD)));
        assertFalse(RoutePlanner.hasArrived(stop, new Position(100, 72, 200, Position.OVERWORLD)));
        assertFalse(RoutePlanner.hasArrived(stop, new Position(100, 64, 200, Position.NETHER)));
    }
}
