package com.minecraftworks.pvctrades.route;

import java.util.Locale;
import java.util.stream.Collectors;

/** The words of the route display, in the web app's wording. */
public final class RouteText {
    private RouteText() {}

    /** A stop in the chat: what it gives in all, from whom, e.g. "108× Diamond from bearishly". */
    public static String describe(Stop stop) {
        String seller = stop.seller();
        return item(stop) + (seller == null ? "" : " from " + seller);
    }

    /**
     * A stop on the shopping list: what it gives and what it costs for all the times it is bought (where the
     * cart came from does not matter), with the shop as the web cart names it, e.g.
     * "108× Diamond ← 1728× Emerald block · Money Talks".
     */
    public static String compact(Stop stop) {
        String shop = stop.shop() != null ? stop.shop() : stop.owner();
        String cost = cost(stop);
        return item(stop) + (cost.isEmpty() ? "" : " ← " + cost) + (shop == null ? "" : " · " + shop);
    }

    /** What the stop gives in all, e.g. "108× Diamond" for 108 trades of 1 Diamond. */
    public static String item(Stop stop) {
        return (long) stop.resultAmount() * stop.quantity() + "× " + stop.result();
    }

    /** What the stop costs in all, e.g. "1728× Emerald block", "6× Emerald + 3× Leather"; empty when unknown. */
    public static String cost(Stop stop) {
        return stop.costs().stream()
                .map(cost -> (long) cost.amount() * stop.quantity() + "× " + cost.name())
                .collect(Collectors.joining(" + "));
    }
    /** e.g. "Overworld", "Nether", "End" */
    public static String worldName(String world) {
        return switch (world) {
            case Position.NETHER -> "Nether";
            case Position.END -> "End";
            default -> "Overworld";
        };
    }

    /** e.g. "350 m", "1.2 km" */
    public static String distance(double blocks) {
        return blocks < 1000 ? Math.round(blocks) + " m" : String.format(Locale.ROOT, "%.1f km", blocks / 1000);
    }
}
