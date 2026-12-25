package com.minecraftworks.pvctrades.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.deals.KnownShops;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;

class FoundShopsTest {
    private static final Position SALMONE = new Position(-178, 99, 131, Position.OVERWORLD);
    private static final Position DUDER = new Position(-116, 65, 116, Position.OVERWORLD);

    private static FoundShops.Shop shop(Position place, FoundShops.Kind kind, long at) {
        return new FoundShops.Shop(place, place.y() + 2.5, "Alessio Salmone", kind, at);
    }

    @Test
    void tellsTheShopkeepersAnswerWithoutOffers() {
        assertTrue(FoundShops.isNoOffersMessage("This shop currently has no offers. Check again later!"));
        assertFalse(FoundShops.isNoOffersMessage("You don't have enough emeralds."));
    }

    @Test
    void keepsOneShopAPlaceAndOneThatOpenedTradesStaysOne() {
        FoundShops found = new FoundShops();

        assertTrue(found.found(shop(SALMONE, FoundShops.Kind.TRADES, 1)));
        assertTrue(found.found(shop(new Position(-177, 100, 131, Position.OVERWORLD), FoundShops.Kind.NO_OFFERS, 2)));
        assertFalse(found.found(shop(new Position(-177, 100, 131, Position.OVERWORLD), FoundShops.Kind.NO_OFFERS, 2)));

        assertEquals(1, found.shops().size());
        assertEquals(FoundShops.Kind.TRADES, found.shops().getFirst().kind());
    }

    @Test
    void keepsTheNewestWhenFull() {
        FoundShops found = new FoundShops();
        for (int i = 0; i <= FoundShops.MAX; i++) {
            found.found(shop(new Position(i * 10, 64, 0, Position.OVERWORLD), FoundShops.Kind.TRADES, i));
        }

        assertEquals(FoundShops.MAX, found.shops().size());
        assertNull(found.at(new Position(0, 64, 0, Position.OVERWORLD)));
    }

    @Test
    void forgetsAShopAddedOrListedByTheWebsite() {
        FoundShops found = new FoundShops();
        found.found(shop(SALMONE, FoundShops.Kind.NO_OFFERS, 1));
        found.found(shop(DUDER, FoundShops.Kind.NO_OFFERS, 2));

        assertTrue(found.forget(SALMONE));
        assertFalse(found.forget(SALMONE));
        assertTrue(found.forgetKnown(new KnownShops(new ShopDeals(1, List.of(), List.of(DUDER)))));
        assertTrue(found.shops().isEmpty());
        assertFalse(found.clear());
    }

    @Test
    void givesTheNearestThatCanBeReachedFromTheWorld() {
        FoundShops found = new FoundShops();
        found.found(shop(SALMONE, FoundShops.Kind.TRADES, 1));
        found.found(shop(DUDER, FoundShops.Kind.NO_OFFERS, 2));
        found.found(shop(new Position(0, 64, 0, Position.END), FoundShops.Kind.TRADES, 3));

        List<FoundShops.Shop> fromSpawn = found.nearest(new Position(-120, 65, 115, Position.OVERWORLD), 5);
        List<FoundShops.Shop> fromNether = found.nearest(new Position(-22, 70, 16, Position.NETHER), 1);

        assertEquals(
                List.of(DUDER, SALMONE),
                fromSpawn.stream().map(FoundShops.Shop::place).toList());
        assertEquals(
                List.of(SALMONE),
                fromNether.stream().map(FoundShops.Shop::place).toList());
    }

    @Test
    void readsBackWhatItWroteAndSkipsWhatItCannotRead() {
        FoundShops found = new FoundShops();
        found.found(shop(SALMONE, FoundShops.Kind.NO_OFFERS, 7));
        found.found(new FoundShops.Shop(DUDER, 67.4, null, FoundShops.Kind.TRADES, 8));

        assertEquals(found.shops(), FoundShops.parse(found.toJson()).shops());
        assertEquals(
                1,
                FoundShops.parse("{\"shops\":[{\"x\":1},"
                                + "{\"x\":1,\"y\":2,\"z\":3,\"world\":\"the_nether\",\"markerY\":4.5,\"kind\":\"TRADES\","
                                + "\"foundAt\":9}]}")
                        .shops()
                        .size());
        assertTrue(FoundShops.parse("not json").shops().isEmpty());
    }
}
