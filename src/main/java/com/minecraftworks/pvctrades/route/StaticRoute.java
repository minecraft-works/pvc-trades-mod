package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A static route's order (ADR-050): an exact port of the website's {@code orderStatic} ({@code src/cart/static-route.ts}).
 * The saved order holds, collected stops included; a trade the cart gained since goes where it adds the least walking,
 * after the stops a flip or chain put first. The web repository's {@code docs/contracts/static-route-vectors.json}
 * holds orders its code gave.
 */
public final class StaticRoute {
    /** Inserting at a later place must save more than this. */
    private static final double EPSILON = 0.001;
    /** Where a route without a stop before begins, as on the website: spawn. */
    private static final Position SPAWN = new Position(0, 0, 0, Position.OVERWORLD);

    private StaticRoute() {}

    /**
     * The items in a static route's order: the saved order first; a new item with a step goes after the last saved
     * one with a step, in their steps' order; any other new item where it adds the least walking after those.
     *
     * @param items the items to visit, in the cart's order
     * @param saved trade keys in the saved order; keys of no item are skipped, a repeated key counts once
     */
    public static <T> List<T> order(List<RouteItem<T>> items, List<String> saved) {
        Map<String, RouteItem<T>> byKey = new HashMap<>();
        items.forEach(item -> byKey.put(item.key(), item));
        List<RouteItem<T>> kept = new ArrayList<>();
        for (String key : new LinkedHashSet<>(saved)) {
            RouteItem<T> item = byKey.get(key);
            if (item != null) {
                kept.add(item);
            }
        }
        Set<RouteItem<T>> known = Collections.newSetFromMap(new IdentityHashMap<>());
        known.addAll(kept);
        List<RouteItem<T>> fresh =
                items.stream().filter(item -> !known.contains(item)).toList();
        int lastStep = 0;
        for (int index = 0; index < kept.size(); index++) {
            if (kept.get(index).step() != null) {
                lastStep = index + 1;
            }
        }
        List<RouteItem<T>> steps = RouteItem.withSteps(fresh);
        List<RouteItem<T>> route = new ArrayList<>(kept.subList(0, lastStep));
        route.addAll(steps);
        route.addAll(kept.subList(lastStep, kept.size()));
        int first = lastStep + steps.size();
        for (RouteItem<T> item : fresh) {
            if (item.step() == null) {
                route.add(cheapestPlace(route, item.place(), first), item);
            }
        }
        return route.stream().map(RouteItem::value).toList();
    }

    /** Where a place adds the least walking: the index to insert it at, from {@code first}. */
    private static int cheapestPlace(List<? extends RouteItem<?>> route, Position place, int first) {
        int best = route.size();
        double bestCost = Double.POSITIVE_INFINITY;
        for (int at = first; at <= route.size(); at++) {
            Position before = at > 0 ? route.get(at - 1).place() : SPAWN;
            double cost;
            if (at < route.size()) {
                Position after = route.get(at).place();
                cost = RouteOptimizer.distance(before, place)
                        + RouteOptimizer.distance(place, after)
                        - RouteOptimizer.distance(before, after);
            } else {
                cost = RouteOptimizer.distance(before, place);
            }
            if (cost < bestCost - EPSILON) {
                bestCost = cost;
                best = at;
            }
        }
        return best;
    }
}
