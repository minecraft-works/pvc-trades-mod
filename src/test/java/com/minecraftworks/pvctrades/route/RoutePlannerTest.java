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

    private static RoutePlan plan(RoutePlan.Mode mode, int fixed, String... keys) {
        return new RoutePlan(List.of(keys), 1, mode, fixed);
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
    void aStaticRouteKeepsItsOrderAndPutsWhatItLacksWhereItAddsTheLeastWalking() {
        Map<String, JsonElement> cart = exampleCart();
        cart.put("b", cartValue(1, 10, 10, Position.OVERWORLD, "Bread"));
        cart.put("far", cartValue(1, 1000, 0, Position.OVERWORLD, "Sand"));
        cart.put("between", cartValue(1, 60, 110, Position.OVERWORLD, "Dirt"));
        JsonObject value = Examples.json("value-route").getAsJsonObject("v").deepCopy();
        value.addProperty("mode", "static");
        value.getAsJsonArray("order").add("b");

        // The example route also names a Nether trade that is not in the cart. "between" lies on the way from the
        // Elytra to the bread, "far" past the bread; where the player is doesn't matter
        assertEquals(
                List.of(ELYTRA, "between", "b", "far"),
                keys(RoutePlanner.openStops(cart, RoutePlan.parse(value), Set.of(), new Position(990, 64, 0, "x"))));
    }

    @Test
    void aStaticRouteCountsTheCollectedStopsPlacesForANewStop() {
        Map<String, JsonElement> cart = new LinkedHashMap<>();
        cart.put("done", cartValue(1, 0, 1000, Position.OVERWORLD, "Sand"));
        cart.put("c", cartValue(1, 5, 0, Position.OVERWORLD, "Bread"));
        cart.put("new", cartValue(1, 0, 10, Position.OVERWORLD, "Dirt"));
        RoutePlan plan = plan(RoutePlan.Mode.STATIC, 0, "done", "c");

        // From spawn to the collected stop, "new" is on the way: before it, so before "c" too
        assertEquals(List.of("new", "c"), keys(RoutePlanner.openStops(cart, plan, Set.of("done"), SPAWN)));
    }

    @Test
    void aStaticRoutePutsANewStopAfterItsFixedSteps() {
        Map<String, JsonElement> cart = new LinkedHashMap<>();
        cart.put("step", cartValue(1, 500, 0, Position.OVERWORLD, "Iron"));
        cart.put("e", cartValue(1, 100, 0, Position.OVERWORLD, "Bread"));
        cart.put("new", cartValue(1, 10, 0, Position.OVERWORLD, "Dirt"));

        // Without the step, "new" would go first: it is on the way from spawn
        assertEquals(
                List.of("step", "e", "new"),
                keys(RoutePlanner.openStops(cart, plan(RoutePlan.Mode.STATIC, 1, "step", "e"), Set.of(), SPAWN)));
    }

    @Test
    void leavesOutCollectedStopsAndTradesBoughtZeroTimes() {
        Map<String, JsonElement> cart = exampleCart();
        cart.put("zero", cartValue(0, 5, 5, Position.OVERWORLD, "Dirt"));
        cart.put("done", cartValue(1, 6, 6, Position.OVERWORLD, "Sand"));

        for (RoutePlan.Mode mode : RoutePlan.Mode.values()) {
            List<Stop> open =
                    RoutePlanner.openStops(cart, plan(mode, 0, ELYTRA, "zero", "done"), Set.of("done"), SPAWN);
            assertEquals(List.of(ELYTRA), keys(open));
        }
    }

    @Test
    void aDynamicRouteIsTheShortestFromThePlayerWhateverTheOrder() {
        Map<String, JsonElement> cart = exampleCart();
        // 20 Nether blocks are 160 overworld blocks: nearer than the Elytra (about 224), farther than the bread
        cart.put("nether", cartValue(1, 20, 0, Position.NETHER, "Quartz"));
        cart.put("near", cartValue(1, 30, 0, Position.OVERWORLD, "Bread"));

        List<String> shortest = List.of("near", "nether", ELYTRA);
        assertEquals(
                shortest,
                keys(RoutePlanner.openStops(
                        cart, plan(RoutePlan.Mode.DYNAMIC, 0, ELYTRA, "nether", "near"), Set.of(), SPAWN)));
        assertEquals(shortest, keys(RoutePlanner.openStops(cart, RoutePlan.NONE, Set.of(), SPAWN)));
        // From the Elytra's shop the other way round
        assertEquals(
                List.of(ELYTRA, "nether", "near"),
                keys(RoutePlanner.openStops(cart, RoutePlan.NONE, Set.of(), new Position(100, 64, 210, "overworld"))));
    }

    @Test
    void aDynamicRouteKeepsItsFixedStepsFirstAndPlansTheRestFromTheLastOpenOne() {
        Map<String, JsonElement> cart = exampleCart();
        cart.put("step1", cartValue(1, 500, 0, Position.OVERWORLD, "Iron"));
        cart.put("step2", cartValue(1, -500, 0, Position.OVERWORLD, "Gold"));
        cart.put("near", cartValue(1, -490, 0, Position.OVERWORLD, "Bread"));
        RoutePlan plan = plan(RoutePlan.Mode.DYNAMIC, 2, "step1", "step2", ELYTRA, "near");

        // The Elytra (100, 200) is nearer the player, but the rest is planned from step 2
        assertEquals(
                List.of("step1", "step2", "near", ELYTRA), keys(RoutePlanner.openStops(cart, plan, Set.of(), SPAWN)));
        // Fixed steps collected: from the player
        assertEquals(
                List.of(ELYTRA, "near"), keys(RoutePlanner.openStops(cart, plan, Set.of("step1", "step2"), SPAWN)));
    }

    @Test
    void readsTheFeedsWorldNamesAsTheProtocolsIds() {
        // Older websites wrote the shop feed's names into the cart
        Stop stop = Stop.fromCart(ELYTRA, cartValue(1, 100, 200, "World", "Lousy map"));
        Stop nether = Stop.fromCart("n", cartValue(1, 20, 0, "World_nether", "Quartz"));

        assertEquals(Position.OVERWORLD, stop.place().world());
        assertTrue(RoutePlanner.hasArrived(stop, new Position(102, 67, 203, Position.OVERWORLD)));
        assertEquals("1× Lousy map from Ann", RouteText.firstStop(stop));
        assertEquals(Position.NETHER, nether.place().world());
        assertEquals(160, SPAWN.distanceTo(nether.place()));
        assertEquals("1× Quartz from Ann in the Nether", RouteText.firstStop(nether));
        assertEquals(
                Position.END,
                Stop.fromCart("e", cartValue(1, 0, 0, "World_the_end", "Eye"))
                        .place()
                        .world());
        assertEquals(Position.END, Position.worldId("minecraft:the_end"));
        assertEquals(Position.OVERWORLD, Position.worldId("WORLD"));
    }

    @Test
    void isAtAStopWithinFourBlocksBothWaysInTheSameWorld() {
        Stop stop = Stop.fromCart(ELYTRA, Examples.json("value-cart").get("v"));
        assertTrue(RoutePlanner.hasArrived(stop, new Position(102, 67, 203, Position.OVERWORLD)));
        assertFalse(RoutePlanner.hasArrived(stop, new Position(104, 64, 200, Position.OVERWORLD)));
        assertFalse(RoutePlanner.hasArrived(stop, new Position(100, 68, 200, Position.OVERWORLD)));
        assertFalse(RoutePlanner.hasArrived(stop, new Position(100, 64, 200, Position.NETHER)));
    }
}
