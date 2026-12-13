package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class RoutePlanTest {
    @Test
    void readsTheExample() {
        JsonObject example = Examples.json("value-route").getAsJsonObject("v");
        RoutePlan plan = RoutePlan.parse(example);

        assertEquals(example.get("mode").getAsString(), plan.mode().wire());
        assertEquals(example.get("fixed").getAsInt(), plan.fixed());
        assertEquals(2, plan.order().size());
        assertEquals(1796735000000L, plan.at());
        assertEquals(example, plan.toJson(null));
    }

    @Test
    void anOlderValueIsDynamicWithNothingFixed() {
        JsonObject older = Examples.json("value-route").getAsJsonObject("v");
        older.remove("mode");
        older.remove("fixed");
        RoutePlan plan = RoutePlan.parse(older);

        assertEquals(RoutePlan.Mode.DYNAMIC, plan.mode());
        assertEquals(0, plan.fixed());
        assertEquals(2, plan.order().size());
        assertEquals(RoutePlan.NONE, RoutePlan.parse(null));
        assertEquals(RoutePlan.NONE, RoutePlan.parse(JsonParser.parseString("[1]")));
    }

    @Test
    void readsTheModeAndTheFixedSteps() {
        RoutePlan plan = RoutePlan.parse(JsonParser.parseString(
                "{\"order\":[\"a\",\"b\",\"c\"],\"at\":5,\"mode\":\"static\",\"fixed\":2,\"later\":true}"));

        assertEquals(new RoutePlan(List.of("a", "b", "c"), 5, RoutePlan.Mode.STATIC, 2), plan);
        assertEquals(List.of("a", "b"), plan.fixedKeys());
        // Not understood: the defaults, and never more fixed than keys
        assertEquals(
                new RoutePlan(List.of("a"), 0, RoutePlan.Mode.DYNAMIC, 1),
                RoutePlan.parse(
                        JsonParser.parseString("{\"order\":[\"a\",3],\"at\":\"x\",\"mode\":\"spiral\",\"fixed\":9}")));
    }

    @Test
    void freezesTheRouteShownWithTheCollectedStopsFirst() {
        RoutePlan plan = new RoutePlan(List.of("step", "c", "gone", "a"), 1, RoutePlan.Mode.DYNAMIC, 1);
        List<String> cart = List.of("a", "b", "c", "d", "step", "unbought");

        RoutePlan frozen = plan.frozen(cart, Set.of("a", "c", "b", "gone"), List.of("step", "d"), 9);

        // Collected in the old order (b, missing from it, after them), the open stops as shown, then the rest
        assertEquals(
                new RoutePlan(List.of("c", "a", "b", "step", "d", "unbought"), 9, RoutePlan.Mode.STATIC, 0), frozen);
        assertEquals(
                new RoutePlan(plan.order(), 10, RoutePlan.Mode.STATIC, 1), plan.withMode(RoutePlan.Mode.STATIC, 10));
    }

    @Test
    void writesTheWholeValueKeepingFieldsItDoesNotKnow() {
        JsonObject previous = JsonParser.parseString("{\"order\":[\"x\"],\"at\":1,\"later\":true}")
                .getAsJsonObject();

        JsonObject json = new RoutePlan(List.of("a", "b"), 7, RoutePlan.Mode.STATIC, 1).toJson(previous);

        assertEquals(
                JsonParser.parseString(
                        "{\"order\":[\"a\",\"b\"],\"at\":7,\"later\":true,\"mode\":\"static\",\"fixed\":1}"),
                json);
        assertEquals("dynamic", RoutePlan.NONE.toJson(null).get("mode").getAsString());
        assertEquals("{\"order\":[\"x\"],\"at\":1,\"later\":true}", previous.toString());
    }
}
