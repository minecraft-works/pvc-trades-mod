package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class RouteTickerTest {
    private final RouteTicker ticker = new RouteTicker();
    private final Map<String, JsonElement> cart = new LinkedHashMap<>();
    private Set<String> collected = Set.of();

    /** The example cart entry (2× Elytra from Ann) at x, 64, 0 in a world. */
    private static JsonElement shop(double x, String world) {
        JsonObject value = Examples.json("value-cart").getAsJsonObject("v").deepCopy();
        JsonObject trade = value.getAsJsonObject("t");
        trade.addProperty("x", x);
        trade.addProperty("z", 0);
        trade.addProperty("world", world);
        return value;
    }

    private static Position at(double x, String world) {
        return new Position(x, 64, 0, world);
    }

    private RouteTicker.Update tick(Position player, long now) {
        return ticker.update(cart, collected, RoutePlan.NONE, player, true, now);
    }

    private List<String> keys() {
        return ticker.route().stream().map(Stop::key).toList();
    }

    @Test
    void reachesAStopAfterStayingThereAndSaysSo() {
        cart.put("elytra", shop(100, Position.OVERWORLD));

        RouteTicker.Update first = tick(at(101, Position.OVERWORLD), 0);
        assertEquals(List.of("Route: 1 stop. First: 2× Elytra from Ann"), first.chat());
        assertEquals(List.of(), first.reached());
        assertEquals(ArrivalTimer.DWELL_MS, ticker.arrivalLeft(ticker.route().getFirst(), 0));
        assertEquals(List.of(), tick(at(101, Position.OVERWORLD), 4_999).reached());

        RouteTicker.Update reached = tick(at(101, Position.OVERWORLD), 5_000);
        assertEquals(List.of("elytra"), reached.reached());
        assertEquals(List.of("✔ 2× Elytra from Ann"), reached.chat());
        assertTrue(
                reached.log().getFirst().contains("ticked off 2× Elytra from Ann"),
                reached.log().toString());
    }

    @Test
    void reachesAStopOnceAVisit() {
        cart.put("elytra", shop(100, Position.OVERWORLD));
        tick(at(100, Position.OVERWORLD), 0);
        assertEquals(List.of("elytra"), tick(at(100, Position.OVERWORLD), 5_000).reached());
        // Not collected yet (the account hasn't answered, or it was unticked elsewhere): not again while still there
        assertEquals(List.of(), tick(at(100, Position.OVERWORLD), 20_000).reached());

        tick(at(200, Position.OVERWORLD), 21_000);
        tick(at(100, Position.OVERWORLD), 22_000);
        assertEquals(
                List.of("elytra"), tick(at(100, Position.OVERWORLD), 27_000).reached());

        collected = Set.of("elytra");
        tick(at(200, Position.OVERWORLD), 28_000);
        tick(at(100, Position.OVERWORLD), 29_000);
        assertEquals(List.of(), tick(at(100, Position.OVERWORLD), 40_000).reached());
        assertEquals(List.of(), ticker.route());
    }

    @Test
    void forgettingTheVisitsStartsTheStayOver() {
        cart.put("elytra", shop(100, Position.OVERWORLD));
        tick(at(100, Position.OVERWORLD), 0);
        ticker.forgetVisits();
        assertEquals(List.of(), tick(at(100, Position.OVERWORLD), 5_000).reached());
        assertEquals(
                List.of("elytra"), tick(at(100, Position.OVERWORLD), 10_000).reached());
    }

    @Test
    void ticksNothingOffAndSaysNothingWhileNotConnected() {
        cart.put("elytra", shop(100, Position.OVERWORLD));

        RouteTicker.Update offline =
                ticker.update(cart, collected, RoutePlan.NONE, at(100, Position.OVERWORLD), false, 0);
        assertEquals(List.of("elytra"), keys());
        assertEquals(List.of(), offline.chat());
        assertTrue(
                offline.log().getFirst().contains("sync not connected yet"),
                offline.log().toString());
        RouteTicker.Update later =
                ticker.update(cart, collected, RoutePlan.NONE, at(100, Position.OVERWORLD), false, 10_000);
        assertEquals(List.of(), later.reached());

        // The stay counts from the first tick connected
        assertEquals(List.of(), tick(at(100, Position.OVERWORLD), 10_000).reached());
        assertEquals(
                List.of("elytra"), tick(at(100, Position.OVERWORLD), 15_000).reached());
    }

    @Test
    void reachesAStopOnlyInItsWorldAndPlansAgainOnAWorldChange() {
        cart.put("west", shop(-100, Position.OVERWORLD));
        cart.put("east", shop(100, Position.OVERWORLD));
        tick(at(1, Position.OVERWORLD), 0);
        assertEquals(List.of("east", "west"), keys());

        // The same x in the Nether is 8 times as far in the overworld: west is nearer from there
        RouteTicker.Update nether = tick(at(-1, Position.NETHER), 1_000);
        assertEquals(List.of("west", "east"), keys());
        assertTrue(
                nether.log().getFirst().contains("(world change)"), nether.log().toString());

        tick(at(100, Position.NETHER), 2_000);
        assertEquals(List.of(), tick(at(100, Position.NETHER), 10_000).reached());
    }

    @Test
    void followsThePlansModeAndSwitchesIt() {
        cart.put("west", shop(-100, Position.OVERWORLD));
        cart.put("east", shop(100, Position.OVERWORLD));
        RoutePlan fixedOrder = new RoutePlan(List.of("west", "east"), 1, RoutePlan.Mode.STATIC, 0);

        ticker.update(cart, collected, fixedOrder, at(99, Position.OVERWORLD), true, 0);
        assertEquals(RoutePlan.Mode.STATIC, ticker.mode());
        assertEquals(List.of("west", "east"), keys());

        tick(at(99, Position.OVERWORLD), 1_000);
        assertEquals(RoutePlan.Mode.DYNAMIC, ticker.mode());
        assertEquals(List.of("east", "west"), keys());

        RoutePlan frozen = ticker.switched(RoutePlan.NONE, RoutePlan.Mode.STATIC, cart.keySet(), collected, 2_000);
        assertEquals(new RoutePlan(List.of("east", "west"), 2_000, RoutePlan.Mode.STATIC, 0), frozen);
        assertEquals(
                new RoutePlan(List.of("west", "east"), 3_000, RoutePlan.Mode.DYNAMIC, 0),
                ticker.switched(fixedOrder, RoutePlan.Mode.DYNAMIC, cart.keySet(), collected, 3_000));
    }

    @Test
    void clearingForgetsTheRouteAndLogsOnce() {
        cart.put("elytra", shop(100, Position.OVERWORLD));
        ticker.update(
                cart,
                collected,
                new RoutePlan(List.of("elytra"), 1, RoutePlan.Mode.STATIC, 0),
                at(0, Position.OVERWORLD),
                true,
                0);

        List<String> log = ticker.clear("left the server", 1_000);
        assertEquals(List.of("[pvctrades] route: route empty (left the server), was 1 stop"), log);
        assertEquals(List.of(), ticker.route());
        assertEquals(RoutePlan.Mode.DYNAMIC, ticker.mode());
        assertEquals(List.of(), ticker.clear("left the server", 2_000));

        // Planned afresh: the route is back
        RouteTicker.Update back = tick(at(0, Position.OVERWORLD), 3_000);
        assertTrue(
                back.log().getFirst().contains("route back, first plan"),
                back.log().toString());
        assertEquals(List.of("Route: 1 stop. First: 2× Elytra from Ann"), back.chat());
    }

    @Test
    void logsWhenTheRouteGoesEmptyAndNotesWithinTheLimit() {
        cart.put("elytra", shop(100, Position.OVERWORLD));
        tick(at(0, Position.OVERWORLD), 0);
        collected = Set.of("elytra");

        RouteTicker.Update empty = tick(at(0, Position.OVERWORLD), 1_000);
        assertEquals(
                List.of("[pvctrades] route: route empty (no open stops: 1 cart entries, 1 collected), was 1 stop"),
                empty.log());
        assertEquals("[pvctrades] route: joined", ticker.note("joined", 2_000));
    }
}
