package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;

class TradeWindowMapsTest {
    private static final Position SHOP = new Position(-71, 51, 50, Position.OVERWORLD);
    private static final List<ShopDeals.Shop> SHOPS = List.of(new ShopDeals.Shop(SHOP, "", "Ann", List.of()));
    /** The shopkeeper stands a block off the shop deals' place. */
    private static final Position SHOPKEEPER = new Position(-70, 51, 50, Position.OVERWORLD);

    private static TradeWindowMaps.Offer offer(String type, String name, @Nullable Integer... ids) {
        return new TradeWindowMaps.Offer(type, name, Arrays.asList(ids));
    }

    @Test
    void keepsOnlyFilledMapsAndBundlesOfMaps() {
        TradeWindowMaps art = TradeWindowMaps.of(List.of(
                offer("ELYTRA", "", 1),
                offer(Link.BUNDLE, "Empty"),
                offer(Link.FILLED_MAP, "Shelf", 5),
                offer("RED_BUNDLE", "Garden", 6, 7)));

        assertEquals(2, art.offers().size());
        assertTrue(TradeWindowMaps.of(List.of(offer(Link.BUNDLE, "Empty"))).isEmpty());
        assertNull(TradeWindowMaps.of(List.of()).notice(id -> true));
    }

    @Test
    void linksEveryMapToTheListedShopsItem() {
        TradeWindowMaps art = TradeWindowMaps.of(
                List.of(offer(Link.FILLED_MAP, "Shelf", 5), offer("RED_BUNDLE", "Garden", 6, null, 7)));

        Map<Integer, Link> links = art.links(SHOPS, SHOPKEEPER);

        assertEquals(Link.map(SHOP, "Shelf", Link.Source.TRADE), links.get(5));
        assertEquals(Link.bundle(SHOP, "RED_BUNDLE", "Garden", 0, 3, Link.Source.TRADE), links.get(6));
        assertEquals(Link.bundle(SHOP, "RED_BUNDLE", "Garden", 2, 3, Link.Source.TRADE), links.get(7));
        assertEquals(Set.of(5, 6, 7), links.keySet());
        // Not a listed shop: no links
        assertEquals(Map.of(), art.links(SHOPS, new Position(0, 64, 0, Position.OVERWORLD)));
    }

    @Test
    void aMapSoldOnItsOwnAndInABundleKeepsItsFirstBundleSlot() {
        TradeWindowMaps art = TradeWindowMaps.of(List.of(
                offer(Link.FILLED_MAP, "Garden 1", 6),
                offer(Link.BUNDLE, "Garden", 8, 6, 6),
                offer(Link.BUNDLE, "", 6)));

        Map<Integer, Link> links = art.links(SHOPS, SHOPKEEPER);

        assertEquals(Link.bundle(SHOP, Link.BUNDLE, "Garden", 1, 3, Link.Source.TRADE), links.get(6));
        assertEquals(2, links.size());
    }

    @Test
    void tellsWhatTheWindowOffersAndHowManyPicturesAreKnown() {
        TradeWindowMaps art = TradeWindowMaps.of(List.of(
                offer(Link.FILLED_MAP, "Shelf", 1),
                offer(Link.FILLED_MAP, "", 2),
                offer(Link.BUNDLE, "Garden", 3, 4, 5, 6),
                offer("RED_BUNDLE", "Fish", 7, 8, 9),
                offer(Link.BUNDLE, "Cow", 10, 11, 12, 1)));

        assertEquals(
                "Map art here: 2 maps, 3 bundles (11 maps) · 9 pictures known",
                art.notice(id -> id != 2 && id != 3 && id != 4));
        assertEquals(
                "Map art here: 1 bundle (1 map) · 0 pictures known",
                TradeWindowMaps.of(List.of(offer(Link.BUNDLE, "", (Integer) null)))
                        .notice(id -> true));
        assertEquals(
                "Map art here: 1 map · 1 picture known",
                TradeWindowMaps.of(List.of(offer(Link.FILLED_MAP, "", 1))).notice(id -> true));
    }

    @Test
    void givesItsBundlesWithTheirMaps() {
        TradeWindowMaps art = TradeWindowMaps.of(
                List.of(offer(Link.FILLED_MAP, "Shelf", 1), offer("RED_BUNDLE", "Garden", 3, null, 5)));

        assertEquals(List.of(new MapArtBundleReport.Bundle("RED_BUNDLE", "Garden", 3)), art.bundles());
    }
}
