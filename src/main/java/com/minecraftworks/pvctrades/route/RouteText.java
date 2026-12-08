package com.minecraftworks.pvctrades.route;

import java.util.Locale;

/** The words of the route display, in the web app's wording. */
public final class RouteText {
    private RouteText() {}

    /** e.g. "2× Elytra from Ann" */
    public static String describe(Stop stop) {
        String seller = stop.seller();
        return stop.quantity() + "× " + stop.result() + (seller == null ? "" : " from " + seller);
    }

    /** e.g. "Red mushroom · nestor_kiwi", "2× Elytra · Ann": the panel's short form. */
    public static String compact(Stop stop) {
        String seller = stop.seller();
        return (stop.quantity() == 1 ? "" : stop.quantity() + "× ")
                + stop.result()
                + (seller == null ? "" : " · " + seller);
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
