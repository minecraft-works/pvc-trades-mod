package com.minecraftworks.pvctrades.route;

import java.util.Locale;
import java.util.stream.Collectors;

/** The words of the route display, in the web app's wording. */
public final class RouteText {
    private RouteText() {}

    /** e.g. "2× Elytra from Ann" */
    public static String describe(Stop stop) {
        String seller = stop.seller();
        return stop.quantity() + "× " + stop.result() + (seller == null ? "" : " from " + seller);
    }

    /**
     * The panel's short form, with what the stop costs in all: e.g. "Emerald block for 9 Diamond ·
     * .xEndKnightx", "2× Elytra for 64 Diamond · Ann".
     */
    public static String compact(Stop stop) {
        String seller = stop.seller();
        String cost = cost(stop);
        return (stop.quantity() == 1 ? "" : stop.quantity() + "× ")
                + stop.result()
                + (cost.isEmpty() ? "" : " for " + cost)
                + (seller == null ? "" : " · " + seller);
    }

    /** What to bring for all the stop's trades, e.g. "64 Diamond", "2 Emerald + 1 Book"; empty when unknown. */
    public static String cost(Stop stop) {
        return stop.costs().stream()
                .map(cost -> cost.amount() * stop.quantity() + " " + cost.name())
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
