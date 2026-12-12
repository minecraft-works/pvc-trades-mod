package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The map art a trade window offers: its filled maps and its bundles that hold filled maps. Gives the maps' exact
 * links to the listed shop's items, the chat's line about them and the bundles for {@code POST /map-art/bundles}.
 */
public final class TradeWindowMaps {
    /**
     * What an offer gives, when it is map art.
     *
     * @param type {@link Link#FILLED_MAP} or a bundle type as the feed writes it ({@code BUNDLE}, {@code RED_BUNDLE}…)
     * @param name the item's custom name, empty for none
     * @param mapIds a filled map's id, or the ids of the filled maps in a bundle in its order; {@code null} for a map
     *     without one
     */
    public record Offer(String type, String name, List<@Nullable Integer> mapIds) {
        // Not a compact constructor: NullAway then reads the parameter's type argument as non-null
        public Offer(String type, String name, List<@Nullable Integer> mapIds) {
            this.type = type;
            this.name = name;
            this.mapIds = Collections.unmodifiableList(new ArrayList<>(mapIds));
        }

        public boolean isBundle() {
            return Link.isBundleType(type);
        }
    }

    private final List<Offer> offers;

    private TradeWindowMaps(List<Offer> offers) {
        this.offers = offers;
    }

    /** The window's map art: its filled maps and its bundles of any colour that hold at least one filled map. */
    public static TradeWindowMaps of(List<Offer> offers) {
        return new TradeWindowMaps(offers.stream()
                .filter(offer -> offer.isBundle()
                        ? !offer.mapIds().isEmpty()
                        : Link.FILLED_MAP.equals(offer.type()) && offer.mapIds().size() == 1)
                .toList());
    }

    /** Whether the window offers no map art. */
    public boolean isEmpty() {
        return offers.isEmpty();
    }

    /** Its offers of map art, in the window's order. */
    public List<Offer> offers() {
        return offers;
    }

    /**
     * Each map id's exact link to the listed shop's item ({@link MapArtLinker#exact}): empty when the shop deals list
     * no shop at the shopkeeper. A map both in a bundle and on its own (copies share a map id), or twice in one bundle,
     * keeps one link: its first bundle slot, as only a trade window tells a bundle's slots, so its link doesn't change
     * back and forth with every look at the window.
     */
    public Map<Integer, Link> links(List<ShopDeals.Shop> shops, Position shopkeeper) {
        Map<Integer, Link> links = new LinkedHashMap<>();
        for (Offer offer : offers) {
            if (!offer.isBundle()) {
                continue;
            }
            List<@Nullable Integer> ids = offer.mapIds();
            for (int part = 0; part < ids.size(); part++) {
                Integer id = ids.get(part);
                if (id != null && !links.containsKey(id)) {
                    Link link = MapArtLinker.exact(shops, shopkeeper, offer.type(), offer.name(), part, ids.size());
                    if (link == null) {
                        return Map.of();
                    }
                    links.put(id, link);
                }
            }
        }
        for (Offer offer : offers) {
            Integer id = offer.isBundle() ? null : offer.mapIds().getFirst();
            if (id != null && !links.containsKey(id)) {
                Link link = MapArtLinker.exact(shops, shopkeeper, Link.FILLED_MAP, offer.name(), null, null);
                if (link == null) {
                    return Map.of();
                }
                links.put(id, link);
            }
        }
        return links;
    }

    /** Its bundles, for {@code POST /map-art/bundles}: each with how many filled maps it holds. */
    public List<MapArtBundleReport.Bundle> bundles() {
        return offers.stream()
                .filter(Offer::isBundle)
                .map(offer -> new MapArtBundleReport.Bundle(
                        offer.type(), offer.name(), offer.mapIds().size()))
                .toList();
    }

    /**
     * The chat's line, e.g. "Map art here: 2 maps, 3 bundles (11 maps) · 9 pictures known"; {@code null} for a window
     * without map art.
     *
     * @param known whether the mod has the picture of a map id
     */
    public @Nullable String notice(IntPredicate known) {
        int maps = 0;
        int bundles = 0;
        int bundled = 0;
        Set<Integer> ids = new HashSet<>();
        for (Offer offer : offers) {
            if (offer.isBundle()) {
                bundles++;
                bundled += offer.mapIds().size();
            } else {
                maps++;
            }
            for (Integer id : offer.mapIds()) {
                if (id != null) {
                    ids.add(id);
                }
            }
        }
        if (maps == 0 && bundles == 0) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        if (maps > 0) {
            parts.add(count(maps, "map"));
        }
        if (bundles > 0) {
            parts.add(count(bundles, "bundle") + " (" + count(bundled, "map") + ")");
        }
        long pictures = ids.stream().filter(known::test).count();
        return "Map art here: " + String.join(", ", parts) + " · " + count((int) pictures, "picture") + " known";
    }

    private static String count(int count, String noun) {
        return count + " " + noun + (count == 1 ? "" : "s");
    }
}
