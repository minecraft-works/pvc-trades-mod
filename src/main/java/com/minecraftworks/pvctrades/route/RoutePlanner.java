package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;

/** Which stops are still to visit, and in what order (docs/sync-protocol.md, "What the mod does"). */
public final class RoutePlanner {
    /**
     * Within this many blocks, horizontally and vertically, the player is at a stop (as on the web); staying
     * {@link ArrivalTimer#DWELL_MS} reaches it.
     */
    public static final double ARRIVAL_DISTANCE = 4;

    private RoutePlanner() {}

    /**
     * The open stops (cart trades bought at least once that are not collected) in visiting order, by the plan's mode:
     *
     * <ul>
     *   <li>static: in the plan's order; open stops it lacks after them, in the shortest order from the last of them
     *       (from {@code from} when there is none);
     *   <li>dynamic: the open fixed steps in their order, then every other open stop in the shortest order from the
     *       last of those, or from {@code from} when none is open.
     * </ul>
     *
     * The shortest order is the website's ({@link RouteOptimizer}), the candidates in the cart's order.
     *
     * @param cart the {@code cart} collection, in its order
     * @param plan the {@code route.plan} value
     * @param collected the keys of the {@code progress} collection
     * @param from where the player is
     */
    public static List<Stop> openStops(
            Map<String, JsonElement> cart, RoutePlan plan, Set<String> collected, Position from) {
        Map<String, Stop> open = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : cart.entrySet()) {
            Stop stop = Stop.fromCart(entry.getKey(), entry.getValue());
            if (stop != null && stop.quantity() > 0 && !collected.contains(stop.key())) {
                open.put(stop.key(), stop);
            }
        }
        List<String> kept = plan.mode() == RoutePlan.Mode.STATIC ? plan.order() : plan.fixedKeys();
        List<Stop> stops = new ArrayList<>();
        for (String key : kept) {
            Stop stop = open.remove(key);
            if (stop != null) {
                stops.add(stop);
            }
        }
        Position origin = stops.isEmpty() ? from : stops.getLast().place();
        List<Stop> rest = new ArrayList<>(open.values());
        for (int index :
                RouteOptimizer.optimalOrder(rest.stream().map(Stop::place).toList(), origin)) {
            stops.add(rest.get(index));
        }
        return stops;
    }

    /** Whether the player is at the stop: same world, closer than {@link #ARRIVAL_DISTANCE} both ways. */
    public static boolean hasArrived(Stop stop, Position player) {
        Position place = stop.place();
        return place.world().equals(player.world())
                && Math.hypot(place.x() - player.x(), place.z() - player.z()) < ARRIVAL_DISTANCE
                && Math.abs(place.y() - player.y()) < ARRIVAL_DISTANCE;
    }
}
