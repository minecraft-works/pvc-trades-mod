package com.minecraftworks.pvctrades.route;

import java.util.Locale;
import java.util.stream.Collectors;

/** The words of the route display, in the web app's wording. */
public final class RouteText {
    private RouteText() {}

    /** One trade, as the web app's chat sentence words it: e.g. "1× Elytra from Ann", "1× Diamond from Bob (×108)". */
    public static String describe(Stop stop) {
        String seller = stop.seller();
        return item(stop)
                + (seller == null ? "" : " from " + seller)
                + (stop.quantity() > 1 ? " (" + count(stop) + ")" : "");
    }

    /**
     * One trade, as the web app's cart lists it: e.g. "1728× Emerald block ← 7× Diamond block · ORES".
     * How many times it is bought is {@link #count}.
     */
    public static String compact(Stop stop) {
        String shop = stop.shop() != null ? stop.shop() : stop.owner();
        String cost = cost(stop);
        return item(stop) + (cost.isEmpty() ? "" : " ← " + cost) + (shop == null ? "" : " · " + shop);
    }

    /** What one trade gives, e.g. "1728× Emerald block". */
    public static String item(Stop stop) {
        return stop.resultAmount() + "× " + stop.result();
    }

    /** What one trade costs, e.g. "16× Emerald block", "2× Emerald + 1× Book"; empty when unknown. */
    public static String cost(Stop stop) {
        return stop.costs().stream()
                .map(cost -> cost.amount() + "× " + cost.name())
                .collect(Collectors.joining(" + "));
    }

    /** How many times the trade is bought, e.g. "×108" (the web cart's stepper). */
    public static String count(Stop stop) {
        return "×" + stop.quantity();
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
