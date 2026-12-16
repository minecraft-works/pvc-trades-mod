package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;
import org.jspecify.annotations.Nullable;

/**
 * The cart's entries read as stops ({@link Stop#fromCart}), kept while the cart stays the same: the route reads the
 * cart every tick, and reading every entry each time was most of the mod's work in a tick. An entry is read again when
 * its value is another {@link JsonElement} (the sync store replaces an entry's value when it changes; values are never
 * changed in place). Used on one thread.
 */
// Values are compared by identity on purpose: an equal value read anew would cost what this saves
@SuppressWarnings("ReferenceEquality")
public final class CartStops {
    private record Read(JsonElement value, @Nullable Stop stop) {}

    private Map<String, Read> read = Map.of();
    /** The cart's keys and values last read, in its order: the same again keeps the stops. */
    private String[] keys = new String[0];

    private JsonElement[] values = new JsonElement[0];
    private List<Stop> valid = List.of();
    private List<Stop> bought = List.of();

    /** The cart's valid stops, in its order. */
    public List<Stop> stops(Map<String, JsonElement> cart) {
        update(cart);
        return valid;
    }

    /** The cart's stops bought at least once, in its order. */
    public List<Stop> bought(Map<String, JsonElement> cart) {
        update(cart);
        return bought;
    }

    private void update(Map<String, JsonElement> cart) {
        if (isSame(cart)) {
            return;
        }
        Map<String, Read> next = new HashMap<>();
        List<Stop> stops = new ArrayList<>();
        String[] nextKeys = new String[cart.size()];
        JsonElement[] nextValues = new JsonElement[cart.size()];
        int i = 0;
        for (Map.Entry<String, JsonElement> entry : cart.entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            Read known = read.get(key);
            Read now = known != null && known.value() == value ? known : new Read(value, Stop.fromCart(key, value));
            next.put(key, now);
            nextKeys[i] = key;
            nextValues[i] = value;
            i++;
            Stop stop = now.stop();
            if (stop != null) {
                stops.add(stop);
            }
        }
        read = next;
        keys = nextKeys;
        values = nextValues;
        valid = List.copyOf(stops);
        bought = valid.stream().filter(stop -> stop.quantity() > 0).toList();
    }

    /** Whether the cart has the same keys with the same values, in the same order, as last read. */
    private boolean isSame(Map<String, JsonElement> cart) {
        if (cart.size() != keys.length) {
            return false;
        }
        int i = 0;
        for (Map.Entry<String, JsonElement> entry : cart.entrySet()) {
            if (entry.getValue() != values[i] || !entry.getKey().equals(keys[i])) {
                return false;
            }
            i++;
        }
        return true;
    }
}
