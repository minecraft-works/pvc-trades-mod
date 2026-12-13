package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Something to visit, for the route's order ({@link CartOrder}, {@link StaticRoute}): a cart trade as the website's
 * {@code CartItem} has it.
 *
 * @param value what is ordered (a {@link Stop})
 * @param key its trade key
 * @param place where it is
 * @param step its place in a flip's or trade chain's order, {@code null} for none
 */
public record RouteItem<T>(
        T value, String key, Position place, @Nullable Integer step) {
    /** The items with a step, sorted by it as the website does (a stable sort: equal steps keep their order). */
    static <T> List<RouteItem<T>> withSteps(List<RouteItem<T>> items) {
        List<RouteItem<T>> steps = new ArrayList<>();
        for (RouteItem<T> item : items) {
            if (item.step() != null) {
                steps.add(item);
            }
        }
        steps.sort(Comparator.comparingInt(RouteItem::stepOrZero));
        return steps;
    }

    private int stepOrZero() {
        Integer value = step;
        return value == null ? 0 : value;
    }
}
