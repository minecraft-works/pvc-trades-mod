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

    /** e.g. "100, 64, 200", "-40, 70, 15 in the Nether" */
    public static String location(Position place) {
        String coordinates = whole(place.x()) + ", " + whole(place.y()) + ", " + whole(place.z());
        return switch (place.world()) {
            case Position.NETHER -> coordinates + " in the Nether";
            case Position.END -> coordinates + " in the End";
            default -> coordinates;
        };
    }

    /** e.g. "350 m", "1.2 km" */
    public static String distance(double blocks) {
        return blocks < 1000 ? Math.round(blocks) + " m" : String.format(Locale.ROOT, "%.1f km", blocks / 1000);
    }

    private static String whole(double value) {
        return Long.toString((long) Math.floor(value));
    }
}
