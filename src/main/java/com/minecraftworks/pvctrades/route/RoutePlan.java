package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/**
 * The {@code route.plan} value (docs/sync-protocol.md): {@code { order, at, mode, fixed }}. A value without
 * {@code mode} is dynamic, without {@code fixed} has none fixed: older values keep working.
 *
 * @param order cart trade keys: in {@link Mode#STATIC}, the route's order; in {@link Mode#DYNAMIC}, the website's plan
 *     from spawn, of which only the fixed steps count
 * @param at when it was planned (ms)
 * @param mode how the route is ordered
 * @param fixed how many of the first keys of {@code order} are a flip's or trade chain's steps, which keep their order
 *     in both modes
 */
public record RoutePlan(List<String> order, long at, Mode mode, int fixed) {
    /** No plan: dynamic, nothing fixed. */
    public static final RoutePlan NONE = new RoutePlan(List.of(), 0, Mode.DYNAMIC, 0);

    /** How the route is ordered. */
    public enum Mode {
        /** Planned again as the player goes: always the shortest from where they are. */
        DYNAMIC,
        /** Never changes: keeps its order (e.g. the order a trade chain gave). */
        STATIC;

        /** As written in the value: {@code dynamic} or {@code static}. */
        public String wire() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public RoutePlan {
        order = List.copyOf(order);
        fixed = Math.clamp(fixed, 0, order.size());
    }

    /** Reads the value; {@link #NONE} for none, and the defaults for fields missing or not understood. */
    public static RoutePlan parse(@Nullable JsonElement value) {
        if (value == null || !value.isJsonObject()) {
            return NONE;
        }
        JsonObject json = value.getAsJsonObject();
        List<String> order = new ArrayList<>();
        JsonElement keys = json.get("order");
        if (keys != null && keys.isJsonArray()) {
            for (JsonElement key : keys.getAsJsonArray()) {
                if (key.isJsonPrimitive() && key.getAsJsonPrimitive().isString()) {
                    order.add(key.getAsString());
                }
            }
        }
        Mode mode = "static".equals(text(json, "mode")) ? Mode.STATIC : Mode.DYNAMIC;
        return new RoutePlan(order, number(json, "at"), mode, (int) Math.min(number(json, "fixed"), Integer.MAX_VALUE));
    }

    /** The fixed steps: the first {@code fixed} keys of {@code order}. */
    public List<String> fixedKeys() {
        return order.subList(0, fixed);
    }

    /** The same plan in another mode, planned now. */
    public RoutePlan withMode(Mode next, long now) {
        return new RoutePlan(order, now, next, fixed);
    }

    /**
     * The static plan that keeps the route the player sees now: the collected stops first, in this plan's order (any
     * it lacks after them, in the cart's order), then the open stops in the order shown, then the rest of the cart (not
     * bought: they keep a place too); nothing fixed.
     *
     * @param cartKeys the cart's keys, in its order
     * @param collected the keys of the {@code progress} collection
     * @param shown the open stops in the order shown now
     */
    public RoutePlan frozen(Collection<String> cartKeys, Set<String> collected, List<String> shown, long now) {
        Set<String> keys = new LinkedHashSet<>();
        for (String key : order) {
            if (collected.contains(key) && cartKeys.contains(key)) {
                keys.add(key);
            }
        }
        for (String key : cartKeys) {
            if (collected.contains(key)) {
                keys.add(key);
            }
        }
        keys.addAll(shown);
        keys.addAll(cartKeys);
        return new RoutePlan(new ArrayList<>(keys), now, Mode.STATIC, 0);
    }

    /**
     * The value to send: the one read with these fields replaced, so fields this version doesn't know stay.
     *
     * @param previous the value read, {@code null} for none
     */
    public JsonObject toJson(@Nullable JsonElement previous) {
        JsonObject json = previous != null && previous.isJsonObject()
                ? previous.getAsJsonObject().deepCopy()
                : new JsonObject();
        JsonArray keys = new JsonArray();
        order.forEach(keys::add);
        json.add("order", keys);
        json.addProperty("at", at);
        json.addProperty("mode", mode.wire());
        json.addProperty("fixed", fixed);
        return json;
    }

    private static @Nullable String text(JsonObject json, String field) {
        JsonElement value = json.get(field);
        return value != null
                        && value.isJsonPrimitive()
                        && value.getAsJsonPrimitive().isString()
                ? value.getAsString()
                : null;
    }

    private static long number(JsonObject json, String field) {
        JsonElement value = json.get(field);
        if (value == null
                || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber()) {
            return 0;
        }
        double number = value.getAsDouble();
        return Double.isFinite(number) && number > 0 ? (long) number : 0;
    }
}
