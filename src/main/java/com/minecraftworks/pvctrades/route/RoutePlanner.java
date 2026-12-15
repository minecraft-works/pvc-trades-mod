package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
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
     * The open stops (cart trades bought at least once that are not collected) in visiting order, by the plan's mode,
     * as the website's {@code orderRouteItems} ({@code src/cart/cart-route.ts}) orders them:
     *
     * <ul>
     *   <li>static ({@link StaticRoute}): every stop bought, collected ones too, in the plan's order; one the plan lacks
     *       goes where it adds the least walking (after the fixed steps), then the collected ones are left out;
     *   <li>dynamic ({@link CartOrder}): the open fixed steps in their order, then every other open stop in the
     *       shortest order ({@link RouteOptimizer}) from the last of those, or from {@code from} when none is open.
     * </ul>
     *
     * A fixed step (the first {@code fixed} keys of the plan's order) is the website's {@code step}: its index there.
     *
     * @param cart the {@code cart} collection, in its order
     * @param plan the {@code route.plan} value
     * @param collected the keys of the {@code progress} collection
     * @param from where the player is
     */
    public static List<Stop> openStops(
            Map<String, JsonElement> cart, RoutePlan plan, Set<String> collected, Position from) {
        List<Stop> stops = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : cart.entrySet()) {
            Stop stop = Stop.fromCart(entry.getKey(), entry.getValue());
            if (stop != null) {
                stops.add(stop);
            }
        }
        return openStops(stops, plan, collected, from);
    }

    /**
     * {@link #openStops(Map, RoutePlan, Set, Position)} of the cart already read.
     *
     * @param cart the cart's valid stops, in its order ({@link CartStops})
     */
    public static List<Stop> openStops(List<Stop> cart, RoutePlan plan, Set<String> collected, Position from) {
        List<String> fixed = plan.fixedKeys();
        List<RouteItem<Stop>> bought = new ArrayList<>();
        for (Stop stop : cart) {
            if (stop.quantity() > 0) {
                int step = fixed.indexOf(stop.key());
                bought.add(new RouteItem<>(stop, stop.key(), stop.place(), step < 0 ? null : step));
            }
        }
        if (plan.mode() == RoutePlan.Mode.STATIC) {
            return StaticRoute.order(bought, plan.order()).stream()
                    .filter(stop -> !collected.contains(stop.key()))
                    .toList();
        }
        List<RouteItem<Stop>> open =
                bought.stream().filter(item -> !collected.contains(item.key())).toList();
        return CartOrder.order(open, from);
    }

    /** Whether the player is at the stop: same world, closer than {@link #ARRIVAL_DISTANCE} both ways. */
    public static boolean hasArrived(Stop stop, Position player) {
        Position place = stop.place();
        double dx = place.x() - player.x();
        double dz = place.z() - player.z();
        // Far on one axis is far: the distance (slow to work out) only near the stop; every stop, every tick
        if (Math.abs(dx) > ARRIVAL_DISTANCE + 1 || Math.abs(dz) > ARRIVAL_DISTANCE + 1) {
            return false;
        }
        return place.world().equals(player.world())
                && Math.hypot(dx, dz) < ARRIVAL_DISTANCE
                && Math.abs(place.y() - player.y()) < ARRIVAL_DISTANCE;
    }
}
