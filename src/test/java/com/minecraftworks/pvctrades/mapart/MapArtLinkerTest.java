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
            new ShopDeals.Shop(BOB, null, "Bob", List.of(offer("FILLED_MAP", "Shelf"), offer("BUNDLE", "Fish"))),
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
    void thePlayerChoosesAmongTheMapsAndBundleSlotsNearby() {
        List<Link> known = List.of(
                Link.bundle(ANN, "Garden", 0, 3, Link.Source.TRADE),
                Link.bundle(ANN, "Garden", 1, 2, Link.Source.TRADE),
                Link.map(ANN, "Shelf", Link.Source.NAME));

        List<MapArtLinker.Choice> choices =
                MapArtLinker.choices(SHOPS, new Position(104, 64, 200, Position.OVERWORLD), known);

        // Ann: one Shelf (listed twice), three Garden slots; Bob: Shelf and a Fish bundle of unknown size; not Cy
        assertEquals(6, choices.size());
        assertEquals("Shelf", choices.getFirst().link().describeItem());
        assertEquals(Link.Source.HAND, choices.getFirst().link().source());
        assertEquals("Bundle “Garden”, map 3 of 3", choices.get(3).link().describeItem());
        assertFalse(choices.get(3).asksForSlot());
        MapArtLinker.Choice fish = choices.get(5);
        assertTrue(fish.asksForSlot());
        assertEquals("Bundle “Fish”", fish.link().describeItem());
        assertEquals("Bob", fish.shop().seller());
    }

    @Test
    void findsTheOfferOfALink() {
        MapArtLinker.Sale shelf = MapArtLinker.sale(SHOPS, Link.map(BOB, "Shelf", Link.Source.NAME));
        MapArtLinker.Sale gone = MapArtLinker.sale(SHOPS, Link.map(BOB, "Sold out", Link.Source.NAME));

        assertEquals("Bob", shelf.shop().seller());
        assertEquals("Shelf", shelf.offer().name());
        assertNull(gone.offer());
        assertNull(MapArtLinker.sale(SHOPS, Link.map(new Position(0, 0, 0, "the_end"), "Shelf", Link.Source.NAME)));
    }

    @Test
    void describesTheLinkedItem() {
        assertEquals("Unnamed map", Link.map(ANN, "", Link.Source.HAND).describeItem());
        assertEquals(
                "Bundle, map 1",
                new Link(1, 2, 3, "overworld", "BUNDLE", "", 0, null, Link.Source.HAND).describeItem());
    }
}
