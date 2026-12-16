package com.minecraftworks.pvctrades.route;

import java.util.Collection;
import java.util.Iterator;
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

    /** Why the route was planned again. */
    public enum Reason {
        /** No plan before (joined, or the route was cleared). */
        FIRST("first plan"),
        /** The cart changed (an entry, or its order). */
        CART("cart"),
        /** A stop was collected or unticked. */
        PROGRESS("progress"),
        /** The {@code route.plan} value changed (mode, order, fixed steps). */
        PLAN("plan"),
        /** The player is in another world. */
        WORLD("world change"),
        /** The player moved more than {@link #REPLAN_DISTANCE} on x or z. */
        MOVED("move re-plan");

        private final String label;

        Reason(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** What a plan was made from; the cart's keys apart, as its order breaks ties. */
    private record Inputs(
            Map<String, JsonElement> cart, List<String> cartOrder, RoutePlan plan, Set<String> collected) {}

    private final CartStops cartStops = new CartStops();
    private List<Stop> stops = List.of();
    private @Nullable Inputs inputs;
    private @Nullable Position plannedAt;
    private @Nullable Reason replanned;

    /**
     * The open stops in visiting order, planned again when needed.
     *
     * @param cart the {@code cart} collection, in its order
     * @param plan the {@code route.plan} value
     * @param collected the keys of the {@code progress} collection
     * @param player where the player is
     */
    public List<Stop> update(Map<String, JsonElement> cart, RoutePlan plan, Set<String> collected, Position player) {
        replanned = reason(cart, plan, collected, player);
        if (replanned != null) {
            stops = RoutePlanner.openStops(cartStops.stops(cart), plan, collected, player);
            // Copied only now: the route is updated every tick and plans again now and then
            inputs = new Inputs(Map.copyOf(cart), List.copyOf(cart.keySet()), plan, Set.copyOf(collected));
            plannedAt = player;
        }
        return stops;
    }

    /** Why the last {@link #update} planned again, {@code null} when it kept the route. */
    public @Nullable Reason replanned() {
        return replanned;
    }

    private @Nullable Reason reason(
            Map<String, JsonElement> cart, RoutePlan plan, Set<String> collected, Position player) {
        Inputs last = inputs;
        Position at = plannedAt;
        if (last == null || at == null) {
            return Reason.FIRST;
        }
        if (!cart.equals(last.cart()) || !inOrder(cart.keySet(), last.cartOrder())) {
            return Reason.CART;
        }
        if (!collected.equals(last.collected())) {
            return Reason.PROGRESS;
        }
        if (!plan.equals(last.plan())) {
            return Reason.PLAN;
        }
        if (!at.world().equals(player.world())) {
            return Reason.WORLD;
        }
        boolean moved =
                Math.abs(player.x() - at.x()) > REPLAN_DISTANCE || Math.abs(player.z() - at.z()) > REPLAN_DISTANCE;
        return moved ? Reason.MOVED : null;
    }

    /** Whether the keys are these, in this order. */
    private static boolean inOrder(Collection<String> keys, List<String> order) {
        if (keys.size() != order.size()) {
            return false;
        }
        Iterator<String> expected = order.iterator();
        for (String key : keys) {
            if (!key.equals(expected.next())) {
                return false;
            }
        }
        return true;
    }

    /** The cart's stops bought at least once, in its order (read once while the cart stays the same). */
    public List<Stop> bought(Map<String, JsonElement> cart) {
        return cartStops.bought(cart);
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
        replanned = null;
    }
}
