package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

class MapArtLinkerTest {
    private static final Position ANN = new Position(100, 64, 200, Position.OVERWORLD);
    private static final Position BOB = new Position(110, 64, 200, Position.OVERWORLD);
    private static final Position FAR = new Position(140, 64, 200, Position.OVERWORLD);

    private static ShopDeals.Offer offer(String type, @Nullable String name) {
        return new ShopDeals.Offer(
                name == null ? type : name, 1, List.of(new Stop.Cost("Diamond", 2)), 3, -12, true, false, type, name);
    }

    private static final List<ShopDeals.Shop> SHOPS = List.of(
            new ShopDeals.Shop(
                    ANN,
                    "3d maps",
                    "Ann",
                    List.of(
                            offer("FILLED_MAP", "Shelf"),
                            offer("FILLED_MAP", "Shelf"),
                            offer("BUNDLE", "Garden"),
                            offer("ELYTRA", null))),
            new ShopDeals.Shop(
                    BOB, null, "Bob", List.of(offer("FILLED_MAP", "Shelf"), offer("LIGHT_BLUE_BUNDLE", "Fish"))),
            new ShopDeals.Shop(FAR, null, "Cy", List.of(offer("FILLED_MAP", "Shelf"))));

    @Test
    void aListedShopsTradeWindowLinksExactly() {
        Position shopkeeper = new Position(101, 65, 199, Position.OVERWORLD);

        assertEquals(
                new Link(100, 64, 200, Position.OVERWORLD, "FILLED_MAP", "Shelf", null, null, Link.Source.TRADE),
                MapArtLinker.exact(SHOPS, shopkeeper, Link.FILLED_MAP, "Shelf", null, null));
        assertEquals(
                new Link(100, 64, 200, Position.OVERWORLD, "BUNDLE", "Garden", 1, 3, Link.Source.TRADE),
                MapArtLinker.exact(SHOPS, shopkeeper, Link.BUNDLE, "Garden", 1, 3));
        assertEquals(
                new Link(100, 64, 200, Position.OVERWORLD, "RED_BUNDLE", "Garden", 0, 2, Link.Source.TRADE),
                MapArtLinker.exact(SHOPS, shopkeeper, "RED_BUNDLE", "Garden", 0, 2));
        assertNull(MapArtLinker.exact(
                SHOPS, new Position(105, 64, 200, Position.OVERWORLD), Link.FILLED_MAP, "Shelf", null, null));
    }

    @Test
    void aNameLinksToTheNearestShopSellingAMapOfThatName() {
        Link nearBob = MapArtLinker.byName(SHOPS, new Position(108, 66, 201, Position.OVERWORLD), "Shelf");
        Link nearAnn = MapArtLinker.byName(SHOPS, new Position(103, 66, 201, Position.OVERWORLD), " Shelf ");

        assertEquals(Link.map(BOB, "Shelf", Link.Source.NAME), nearBob);
        assertEquals(Link.map(ANN, "Shelf", Link.Source.NAME), nearAnn);
        assertNull(MapArtLinker.byName(SHOPS, new Position(160, 64, 200, Position.OVERWORLD), "Shelf"));
        assertNull(MapArtLinker.byName(SHOPS, new Position(100, 64, 200, Position.NETHER), "Shelf"));
        assertNull(MapArtLinker.byName(SHOPS, ANN, "Garden"));
        assertNull(MapArtLinker.byName(SHOPS, ANN, " "));
    }

    @Test
    void describesTheLinkedItem() {
        assertEquals("Unnamed map", Link.map(ANN, "", Link.Source.HAND).describeItem());
        assertEquals(
                "Bundle, map 1",
                new Link(1, 2, 3, "overworld", "BUNDLE", "", 0, null, Link.Source.HAND).describeItem());
        assertEquals(
                "Red bundle “Garden”, map 2 of 4",
                Link.bundle(ANN, "RED_BUNDLE", "Garden", 1, 4, Link.Source.HAND).describeItem());
    }

    @Test
    void bundlesOfEveryColourAreBundles() {
        for (String type : List.of("BUNDLE", "RED_BUNDLE", "LIGHT_BLUE_BUNDLE")) {
            assertTrue(Link.isBundleType(type), type);
        }
        for (String type : List.of("FILLED_MAP", "BUNDLES", "_BUNDLE", "red_bundle", "RED BUNDLE")) {
            assertFalse(Link.isBundleType(type), type);
        }
        assertFalse(Link.isBundleType(null));
    }

    @Test
    void theShopsByMapNameLinkAsEachPictureAlone() {
        MapArtLinker.Names names = new MapArtLinker.Names(SHOPS);
        for (int x = 80; x <= 160; x += 5) {
            for (String name : List.of("Shelf", " Shelf ", "Garden", "Fish", "", "Nothing")) {
                for (String world : List.of(Position.OVERWORLD, Position.NETHER)) {
                    Position seen = new Position(x, 66, 201, world);
                    assertEquals(MapArtLinker.byName(SHOPS, seen, name), names.byName(seen, name), seen + " " + name);
                }
            }
        }
        // As near to Ann as to Bob: the first listed
        assertEquals(
                Link.map(ANN, "Shelf", Link.Source.NAME),
                names.byName(new Position(105, 64, 200, Position.OVERWORLD), "Shelf"));
    }
}
