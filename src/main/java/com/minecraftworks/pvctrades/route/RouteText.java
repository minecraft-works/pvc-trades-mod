package com.minecraftworks.pvctrades.route;

import java.util.Locale;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

/** The words of the route display, in the web app's wording. */
public final class RouteText {
    private RouteText() {}

    /** A stop in the chat: what it gives in all, from whom, e.g. "108× Diamond from bearishly". */
    public static String describe(Stop stop) {
        String seller = stop.seller();
        return item(stop) + (seller == null ? "" : " from " + seller);
    }

    /**
     * A stop as the web's trade line, in the order it happens: what you hand over, then what you get, each for
     * all the times it is bought (where the cart came from does not matter), and the shop as the web cart names it.
     *
     * @param give e.g. "1728× Emerald block"; empty when unknown
     * @param get  e.g. "108× Diamond": the side to make stronger
     * @param shop e.g. "Money Talks", or {@code null}
     */
    public record TradeLine(
            String give, String get, @Nullable String shop) {
        /** e.g. "1728× Emerald block → 108× Diamond · Money Talks" */
        public String text() {
            return (give.isEmpty() ? "" : give + " " + ARROW + " ") + get + (shop == null ? "" : " · " + shop);
        }
    }

    /** Between what a trade takes and what it gives, as on the web. */
    public static final String ARROW = "→";

    /** A stop on the shopping list, give → get, e.g. "1728× Emerald block → 108× Diamond · Money Talks". */
    public static TradeLine line(Stop stop) {
        return new TradeLine(cost(stop), item(stop), stop.shop() != null ? stop.shop() : stop.owner());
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
        return switch (Position.worldId(world)) {
            case Position.NETHER -> "Nether";
            case Position.END -> "End";
            default -> "Overworld";
        };
    }

    /** The chat's first stop of a new route, e.g. "1× Lousy map from Ann", "… in the Nether" (the overworld unsaid). */
    public static String firstStop(Stop stop) {
        String world = stop.place().world();
        return describe(stop) + (Position.OVERWORLD.equals(world) ? "" : " in the " + worldName(world));
    }

    /** How the route is ordered, for the chat: "Route: static (keeps its order)". */
    public static String mode(RoutePlan.Mode mode) {
        return mode == RoutePlan.Mode.STATIC
                ? "Route: static (keeps its order)"
                : "Route: dynamic (shortest from where you are)";
    }

    /** e.g. "350 m", "1.2 km" */
    public static String distance(double blocks) {
        return blocks < 1000 ? Math.round(blocks) + " m" : String.format(Locale.ROOT, "%.1f km", blocks / 1000);
    }
}
