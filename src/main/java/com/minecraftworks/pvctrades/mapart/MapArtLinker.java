package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Links pictures to the items listed shops sell (ADR-049 §4 in the web repository): exactly from a listed
 * shop's trade window, by the custom name of a filled map a shop nearby sells, or by the player's choice.
 */
public final class MapArtLinker {
    /** A filled map's name links it to a shop this close to where the picture was seen (blocks). */
    public static final double NAME_DISTANCE = 16;
    /** The player chooses among the shops this close to where it was seen. */
    public static final double CHOICE_DISTANCE = 32;

    private MapArtLinker() {}

    /**
     * A shop's item the player may link a picture to.
     *
     * @param link the item; a bundle of unknown size has no {@code part}: ask the player for the slot
     * @param distance from where the picture was seen, in blocks
     */
    public record Choice(ShopDeals.Shop shop, ShopDeals.Offer offer, Link link, double distance) {
        /** A bundle whose size isn't known: the player says which slot. */
        public boolean asksForSlot() {
            return link.isBundle() && link.part() == null;
        }
    }

    /**
     * A linked item as the shop deals show it.
     *
     * @param offer its offer, {@code null} when the shop deals no longer have it (out of stock)
     */
    public record Sale(ShopDeals.Shop shop, ShopDeals.@Nullable Offer offer) {}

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
        if (wanted.isEmpty()) {
            return null;
        }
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

    /**
     * The filled maps and bundles of the listed shops within {@link #CHOICE_DISTANCE} of where a picture was
     * seen, nearest shop first: a bundle with each of its slots when its size is known.
     *
     * @param known links the cache has, for the bundles' sizes
     */
    public static List<Choice> choices(List<ShopDeals.Shop> shops, Position seen, Collection<Link> known) {
        List<Choice> choices = new ArrayList<>();
        for (ShopDeals.Shop shop : shops) {
            double distance = distance(shop.place(), seen);
            if (distance > CHOICE_DISTANCE) {
                continue;
            }
            Set<String> listed = new HashSet<>();
            for (ShopDeals.Offer offer : shop.offers()) {
                String type = offer.type();
                String name = name(offer);
                if (type == null || !listed.add(type + "\n" + name)) {
                    continue;
                }
                if (Link.FILLED_MAP.equals(type)) {
                    choices.add(new Choice(shop, offer, Link.map(shop.place(), name, Link.Source.HAND), distance));
                } else if (Link.isBundleType(type)) {
                    choices.addAll(bundle(shop, offer, type, name, distance, known));
                }
            }
        }
        choices.sort(Comparator.comparingDouble(Choice::distance));
        return choices;
    }

    /** The shop of a link and its offer of the linked item, as the shop deals have them. */
    public static @Nullable Sale sale(List<ShopDeals.Shop> shops, Link link) {
        for (ShopDeals.Shop shop : shops) {
            if (!link.isAt(shop.place())) {
                continue;
            }
            for (ShopDeals.Offer offer : shop.offers()) {
                if (link.type().equals(offer.type()) && link.name().equals(name(offer))) {
                    return new Sale(shop, offer);
                }
            }
            return new Sale(shop, null);
        }
        return null;
    }

    /** The size of a bundle of a shop, from the links the cache has; {@code null} when unknown. */
    static @Nullable Integer bundleSize(Position shop, String type, String name, Collection<Link> known) {
        @Nullable Integer size = null;
        for (Link link : known) {
            Integer parts = link.parts();
            if (link.type().equals(type) && link.isAt(shop) && link.name().equals(name) && parts != null) {
                size = size == null ? parts : Math.max(size, parts);
            }
        }
        return size;
    }

    private static List<Choice> bundle(
            ShopDeals.Shop shop,
            ShopDeals.Offer offer,
            String type,
            String name,
            double distance,
            Collection<Link> known) {
        Integer size = bundleSize(shop.place(), type, name, known);
        if (size == null) {
            return List.of(new Choice(
                    shop, offer, Link.bundle(shop.place(), type, name, null, null, Link.Source.HAND), distance));
        }
        List<Choice> slots = new ArrayList<>();
        for (int part = 0; part < Math.min(size, Link.MAX_PARTS); part++) {
            slots.add(new Choice(
                    shop, offer, Link.bundle(shop.place(), type, name, part, size, Link.Source.HAND), distance));
        }
        return slots;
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
