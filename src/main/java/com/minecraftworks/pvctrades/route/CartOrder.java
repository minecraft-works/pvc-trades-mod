package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * A dynamic route's order: an exact port of the website's {@code orderCartItems} ({@code src/cart/cart-order.ts},
 * ADR-047): the items with a step first, in their steps' order (equal steps keep their order), then the rest in the
 * shortest order ({@link RouteOptimizer}) from the last of those, or from the origin. The web repository's
 * {@code docs/contracts/cart-order-vectors.json} holds orders its code gave.
 */
public final class CartOrder {
    private CartOrder() {}

    /**
     * The items in visiting order.
     *
     * @param items the items to visit, in the cart's order
     * @param origin where the route starts when no item has a step; {@code null} for 0, 0 in the overworld
     */
    public static <T> List<T> order(List<RouteItem<T>> items, @Nullable Position origin) {
        List<RouteItem<T>> fixed = RouteItem.withSteps(items);
        List<RouteItem<T>> rest =
                items.stream().filter(item -> item.step() == null).toList();
        Position start = fixed.isEmpty() ? origin : fixed.getLast().place();
        List<T> ordered = new ArrayList<>(items.size());
        fixed.forEach(item -> ordered.add(item.value()));
        for (int index :
                RouteOptimizer.optimalOrder(rest.stream().map(RouteItem::place).toList(), start)) {
            ordered.add(rest.get(index).value());
        }
        return ordered;
    }
}
