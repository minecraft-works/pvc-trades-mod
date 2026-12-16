package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class CartStopsTest {
    private final CartStops stops = new CartStops();

    private static JsonElement entry(int quantity, int x) {
        return JsonParser.parseString("{\"q\":" + quantity + ",\"t\":{\"x\":" + x
                + ",\"y\":64,\"z\":0,\"world\":\"overworld\",\"result\":\"Elytra\",\"resultAmount\":1,"
                + "\"costs\":[{\"name\":\"Diamond\",\"amount\":3}],\"owner\":\"Ann\"}}");
    }

    private static List<String> keys(List<Stop> stops) {
        return stops.stream().map(Stop::key).toList();
    }

    @Test
    void readsTheCartInItsOrderLeavingOutInvalidEntries() {
        Map<String, JsonElement> cart = new LinkedHashMap<>();
        cart.put("b", entry(2, 10));
        cart.put("broken", JsonParser.parseString("{\"q\":1}"));
        cart.put("a", entry(0, 20));

        assertEquals(List.of("b", "a"), keys(stops.stops(cart)));
        assertEquals(List.of("b"), keys(stops.bought(cart)));
        assertEquals(Stop.fromCart("b", cart.get("b")), stops.stops(cart).getFirst());
    }

    @Test
    void keepsTheStopsWhileTheCartHasTheSameValues() {
        Map<String, JsonElement> cart = new LinkedHashMap<>();
        cart.put("a", entry(1, 10));
        cart.put("b", entry(1, 20));
        List<Stop> first = stops.stops(cart);

        // Another map with the same values, as the sync store makes after a change elsewhere
        assertSame(first, stops.stops(new LinkedHashMap<>(cart)));
        assertSame(stops.bought(cart), stops.bought(new LinkedHashMap<>(cart)));
    }

    @Test
    void readsAgainWhatChangedOnly() {
        Map<String, JsonElement> cart = new LinkedHashMap<>();
        cart.put("a", entry(1, 10));
        cart.put("b", entry(1, 20));
        Stop a = stops.stops(cart).getFirst();

        cart.put("b", entry(3, 20));
        List<Stop> changed = stops.stops(cart);
        assertSame(a, changed.getFirst());
        assertEquals(3, changed.get(1).quantity());

        // The same value under another order, an entry removed, one added
        Map<String, JsonElement> reordered = new LinkedHashMap<>();
        reordered.put("c", entry(1, 30));
        reordered.put("a", cart.get("a"));
        List<Stop> next = stops.stops(reordered);
        assertNotSame(changed, next);
        assertEquals(List.of("c", "a"), keys(next));
        assertSame(a, next.get(1));
        assertEquals(List.of(), stops.stops(Map.of()));
    }
}
