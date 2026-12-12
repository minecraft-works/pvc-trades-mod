package com.minecraftworks.pvctrades.route;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import org.jspecify.annotations.Nullable;

/**
 * The route the player follows, planned again ({@link RoutePlanner#openStops}) only when something it depends on
 * changed: the cart, the progress or the plan (here or on another device), the player's world, or the player moved
 * more than {@link #REPLAN_DISTANCE} blocks on x or z since it was last planned. Used on one thread.
 */
public final class LiveRoute {
    /** Moving this far on x or z (blocks, in the player's world) since the last plan plans again. */
    public static final double REPLAN_DISTANCE = 10;

    /** What a plan was made from; the cart's keys apart, as its order breaks ties. */
    private record Inputs(
            Map<String, JsonElement> cart, List<String> cartOrder, RoutePlan plan, Set<String> collected) {}

    private List<Stop> stops = List.of();
    private @Nullable Inputs inputs;
    private @Nullable Position plannedAt;

    /**
     * The open stops in visiting order, planned again when needed.
     *
     * @param cart the {@code cart} collection, in its order
     * @param plan the {@code route.plan} value
     * @param collected the keys of the {@code progress} collection
     * @param player where the player is
     */
    public List<Stop> update(Map<String, JsonElement> cart, RoutePlan plan, Set<String> collected, Position player) {
        Inputs next = new Inputs(Map.copyOf(cart), List.copyOf(cart.keySet()), plan, Set.copyOf(collected));
        Position at = plannedAt;
        if (!next.equals(inputs)
                || at == null
                || !at.world().equals(player.world())
                || Math.abs(player.x() - at.x()) > REPLAN_DISTANCE
                || Math.abs(player.z() - at.z()) > REPLAN_DISTANCE) {
            stops = RoutePlanner.openStops(cart, plan, collected, player);
            inputs = next;
            plannedAt = player;
        }
        return stops;
    }

    /** The open stops as last planned. */
    public List<Stop> stops() {
        return stops;
    }

    /** Forgets the route, e.g. when the player leaves: the next update plans afresh. */
    public void clear() {
        stops = List.of();
        inputs = null;
        plannedAt = null;
    }
}
