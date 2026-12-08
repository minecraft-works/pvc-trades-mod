package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/** Which stops are still to visit, and in what order (docs/sync-protocol.md, "What the mod does"). */
public final class RoutePlanner {
    /** Within this many blocks, horizontally and vertically, a stop counts as reached (as on the web). */
    public static final double ARRIVAL_DISTANCE = 8;

    private RoutePlanner() {}

    /**
     * The open stops: cart trades bought at least once that are not collected,
     * in the order of the published route. Without a route, or when the cart
     * has trades the route lacks, nearest first from {@code from}.
     *
     * @param cart      the {@code cart} collection
     * @param plan      the {@code route.plan} value, or {@code null}
     * @param collected the keys of the {@code progress} collection
     * @param from      where the player is
     */
    public static List<Stop> openStops(
            Map<String, JsonElement> cart, @Nullable JsonElement plan, Set<String> collected, Position from) {
        Map<String, Stop> open = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : cart.entrySet()) {
            Stop stop = Stop.fromCart(entry.getKey(), entry.getValue());
            if (stop != null && stop.quantity() > 0 && !collected.contains(stop.key())) {
                open.put(stop.key(), stop);
            }
        }
        List<String> order = planOrder(plan);
        if (order != null && order.containsAll(open.keySet())) {
            List<Stop> stops = new ArrayList<>();
            for (String key : order) {
                Stop stop = open.remove(key);
                if (stop != null) {
                    stops.add(stop);
                }
            }
            return stops;
        }
        return nearestFirst(open.values(), from);
    }

    /** Whether the player is at the stop: same world, closer than {@link #ARRIVAL_DISTANCE} both ways. */
    public static boolean hasArrived(Stop stop, Position player) {
        Position place = stop.place();
        return place.world().equals(player.world())
                && Math.hypot(place.x() - player.x(), place.z() - player.z()) < ARRIVAL_DISTANCE
                && Math.abs(place.y() - player.y()) < ARRIVAL_DISTANCE;
    }

    private static @Nullable List<String> planOrder(@Nullable JsonElement plan) {
        if (plan == null || !plan.isJsonObject()) {
            return null;
        }
        JsonObject object = plan.getAsJsonObject();
        if (!object.has("order") || !object.get("order").isJsonArray()) {
            return null;
        }
        JsonArray array = object.getAsJsonArray("order");
        List<String> keys = new ArrayList<>(array.size());
        for (JsonElement key : array) {
            keys.add(key.getAsString());
        }
        return keys;
    }

    /** Nearest neighbour: each next stop is the closest to the previous one, in overworld blocks. */
    private static List<Stop> nearestFirst(Iterable<Stop> stops, Position from) {
        List<Stop> left = new ArrayList<>();
        stops.forEach(left::add);
        List<Stop> ordered = new ArrayList<>(left.size());
        Position at = from;
        while (!left.isEmpty()) {
            Position here = at;
            Stop nearest = left.stream()
                    .min(Comparator.comparingDouble(stop -> here.distanceTo(stop.place())))
                    .orElseThrow();
            left.remove(nearest);
            ordered.add(nearest);
            at = nearest.place();
        }
        return ordered;
    }
}
