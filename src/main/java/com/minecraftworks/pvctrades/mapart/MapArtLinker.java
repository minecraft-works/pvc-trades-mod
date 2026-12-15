package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Links pictures to the items listed shops sell (ADR-049 §4 in the web repository): exactly from a listed
 * shop's trade window, or by the custom name of a filled map a shop nearby sells.
 */
public final class MapArtLinker {
    /** A filled map's name links it to a shop this close to where the picture was seen (blocks). */
    public static final double NAME_DISTANCE = 16;

    private MapArtLinker() {}

    /**
     * The exact link of a map a trade window offered: as itself, or in a bundle.
     *
     * @param shops the shops of the shop deals
     * @param shopkeeper where the trade window's shopkeeper stands
     * @param type {@link Link#FILLED_MAP} or a bundle type ({@code BUNDLE}, {@code RED_BUNDLE}…): what the offer gives
     * @param name the offered item's custom name, empty for none
     * @param part for a bundle, the map's place among its maps (0 first); else {@code null}
     * @param parts for a bundle, how many maps it holds; else {@code null}
     * @return the link, or {@code null} when the shop deals list no shop there
     */
    public static @Nullable Link exact(
            List<ShopDeals.Shop> shops,
            Position shopkeeper,
            String type,
            String name,
            @Nullable Integer part,
            @Nullable Integer parts) {
        ShopDeals.Shop shop = ShopReport.listedShop(shops, shopkeeper);
        if (shop == null) {
            return null;
        }
        return Link.isBundleType(type) && part != null && parts != null
                ? Link.bundle(shop.place(), type, name, part, parts, Link.Source.TRADE)
                : Link.map(shop.place(), name, Link.Source.TRADE);
    }

    /**
     * The link of a named picture: the nearest listed shop within {@link #NAME_DISTANCE} of where it was seen
     * that sells a filled map of that name.
     *
     * @return the link, or {@code null} for an unnamed picture or no such shop
     */
    public static @Nullable Link byName(List<ShopDeals.Shop> shops, Position seen, String name) {
        String wanted = name.strip();
        return wanted.isEmpty() ? null : nearest(shops, seen, wanted);
    }

    /**
     * The shops by the names of the filled maps they sell, for linking many pictures at once: {@link #byName} of each
     * looked at every shop of the server (thousands), this only at the shops selling a map of the name.
     */
    public static final class Names {
        private final Map<String, List<ShopDeals.Shop>> shops = new HashMap<>();

        public Names(List<ShopDeals.Shop> all) {
            for (ShopDeals.Shop shop : all) {
                Set<String> sold = new HashSet<>();
                for (ShopDeals.Offer offer : shop.offers()) {
                    if (Link.FILLED_MAP.equals(offer.type())
                            && sold.add(name(offer).strip())) {
                        shops.computeIfAbsent(name(offer).strip(), key -> new ArrayList<>())
                                .add(shop);
                    }
                }
            }
        }

        /** {@link #byName} of the shops this was made of. */
        public @Nullable Link byName(Position seen, String name) {
            String wanted = name.strip();
            return wanted.isEmpty() ? null : nearest(shops.getOrDefault(wanted, List.of()), seen, wanted);
        }
    }

    /** The nearest of the shops within {@link #NAME_DISTANCE} selling a map named so; on a tie the first. */
    private static @Nullable Link nearest(List<ShopDeals.Shop> shops, Position seen, String wanted) {
        ShopDeals.@Nullable Shop nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (ShopDeals.Shop shop : shops) {
            double distance = distance(shop.place(), seen);
            if (distance > NAME_DISTANCE || distance >= nearestDistance) {
                continue;
            }
            for (ShopDeals.Offer offer : shop.offers()) {
                if (Link.FILLED_MAP.equals(offer.type())
                        && wanted.equals(name(offer).strip())) {
                    nearest = shop;
                    nearestDistance = distance;
                    break;
                }
            }
        }
        return nearest == null ? null : Link.map(nearest.place(), name(wanted, nearest), Link.Source.NAME);
    }

    /** The name as the shop's offer writes it (the feed's spaces kept), so the website matches it. */
    private static String name(String wanted, ShopDeals.Shop shop) {
        for (ShopDeals.Offer offer : shop.offers()) {
            if (Link.FILLED_MAP.equals(offer.type())
                    && wanted.equals(name(offer).strip())) {
                return name(offer);
            }
        }
        return wanted;
    }

    private static String name(ShopDeals.Offer offer) {
        String name = offer.name();
        return name == null ? "" : name;
    }

    /** Between two blocks, in blocks; infinite across worlds. */
    private static double distance(Position shop, Position seen) {
        if (!shop.world().equals(seen.world())) {
            return Double.POSITIVE_INFINITY;
        }
        return Math.sqrt(square(Math.floor(shop.x()) - Math.floor(seen.x()))
                + square(Math.floor(shop.y()) - Math.floor(seen.y()))
                + square(Math.floor(shop.z()) - Math.floor(seen.z())));
    }

    private static double square(double value) {
        return value * value;
    }
}
