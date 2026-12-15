package com.minecraftworks.pvctrades.deals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

/** Which shops' deals show around the player, and their words (in the web app's wording). */
public final class DealText {
    /** Shops further up or down than this are on another floor: not shown. */
    private static final double MAX_HEIGHT_DIFFERENCE = 12;

    private DealText() {}

    /** A shop near the player, with its horizontal distance in blocks. */
    public record Nearby(ShopDeals.Shop shop, double distance) {}

    /** How far the shopkeeper's box reaches past its block on each side, so aiming at its edge still counts. */
    private static final double SHOPKEEPER_MARGIN = 0.15;
    /** Height of the shopkeeper's box above its block (a villager is just under 2 blocks tall). */
    private static final double SHOPKEEPER_HEIGHT = 2.1;

    /**
     * The shop whose shopkeeper the player looks at: the first one a ray from the eyes along the view hits,
     * each shopkeeper a villager-sized box on its block.
     *
     * @param shops the shops around the player that can be seen
     * @param eye the player's eyes
     * @param look the view direction (any length)
     * @return the shop, or {@code null} when the crosshair is on none of them
     */
    public static @Nullable Nearby lookedAt(List<Nearby> shops, Position eye, Position look) {
        @Nullable Nearby nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (Nearby near : shops) {
            Position place = near.shop().place();
            double[] min = {
                Math.floor(place.x()) - SHOPKEEPER_MARGIN,
                Math.floor(place.y()),
                Math.floor(place.z()) - SHOPKEEPER_MARGIN
            };
            double[] max = {
                Math.floor(place.x()) + 1 + SHOPKEEPER_MARGIN,
                Math.floor(place.y()) + SHOPKEEPER_HEIGHT,
                Math.floor(place.z()) + 1 + SHOPKEEPER_MARGIN
            };
            double hit = rayHitsBox(
                    new double[] {eye.x(), eye.y(), eye.z()}, new double[] {look.x(), look.y(), look.z()}, min, max);
            if (hit < nearestDistance) {
                nearestDistance = hit;
                nearest = near;
            }
        }
        return nearest;
    }

    /** How far along the ray it enters the box (slab test), or infinity when it misses or the box is behind. */
    private static double rayHitsBox(double[] origin, double[] direction, double[] min, double[] max) {
        double enter = 0;
        double exit = Double.POSITIVE_INFINITY;
        for (int axis = 0; axis < 3; axis++) {
            if (direction[axis] == 0) {
                if (origin[axis] < min[axis] || origin[axis] > max[axis]) {
                    return Double.POSITIVE_INFINITY;
                }
                continue;
            }
            double near = (min[axis] - origin[axis]) / direction[axis];
            double far = (max[axis] - origin[axis]) / direction[axis];
            enter = Math.max(enter, Math.min(near, far));
            exit = Math.min(exit, Math.max(near, far));
        }
        return enter <= exit ? enter : Double.POSITIVE_INFINITY;
    }

    /**
     * The shops in the player's world within {@code radius} blocks, nearest first.
     *
     * @param max at most this many
     */
    public static List<Nearby> nearby(List<ShopDeals.Shop> shops, Position player, double radius, int max) {
        List<Nearby> near = new ArrayList<>();
        for (ShopDeals.Shop shop : shops) {
            Position place = shop.place();
            if (!place.world().equals(player.world()) || Math.abs(place.y() - player.y()) > MAX_HEIGHT_DIFFERENCE) {
                continue;
            }
            double dx = place.x() + 0.5 - player.x();
            double dz = place.z() + 0.5 - player.z();
            // Far on one axis is far: the distance (slow to work out) only for the shops around, of thousands
            if (Math.abs(dx) > radius + 1 || Math.abs(dz) > radius + 1) {
                continue;
            }
            double distance = Math.hypot(dx, dz);
            if (distance <= radius) {
                near.add(new Nearby(shop, distance));
            }
        }
        near.sort(Comparator.comparingDouble(Nearby::distance));
        return near.size() > max ? List.copyOf(near.subList(0, max)) : near;
    }

    /** The shop's offer worth showing first: its best good deal, else its first offer. */
    public static ShopDeals.Offer highlight(ShopDeals.Shop shop) {
        return shop.offers().stream()
                .filter(offer -> Boolean.TRUE.equals(offer.good()) && !offer.estimate() && offer.deal() != null)
                .min(Comparator.comparingInt(offer -> offer.deal() == null ? 0 : offer.deal()))
                .orElse(shop.offers().getFirst());
    }

    /** e.g. "16× Phantom membrane" */
    public static String item(ShopDeals.Offer offer) {
        return offer.amount() + "× " + offer.item();
    }

    /** What the offer costs, e.g. "1× Diamond + 8× Emerald"; empty when unknown. */
    public static String price(ShopDeals.Offer offer) {
        return offer.costs().stream().map(DealText::cost).collect(Collectors.joining(" + "));
    }

    /** e.g. "−18%", "+42%", "≈−40%" for an estimate; empty without a Deal %. */
    public static String deal(ShopDeals.Offer offer) {
        Integer deal = offer.deal();
        if (deal == null) {
            return "";
        }
        String sign = deal < 0 ? "−" : deal > 0 ? "+" : "±";
        return (offer.estimate() ? "≈" : "") + sign + Math.abs(deal) + "%";
    }

    /** e.g. "4 left"; empty for unlimited stock. */
    public static String stock(ShopDeals.Offer offer) {
        Integer stock = offer.stock();
        return stock == null ? "" : stock + " left";
    }

    /** The header of a shop's label, e.g. "Ann's shop · 6 m"; the seller may be unknown. */
    public static String header(ShopDeals.Shop shop, double distance) {
        @Nullable String seller = shop.seller();
        return (seller == null ? "Shop" : seller) + " · " + Math.round(distance) + " m";
    }

    private static String cost(Stop.Cost cost) {
        return cost.amount() + "× " + cost.name();
    }
}
