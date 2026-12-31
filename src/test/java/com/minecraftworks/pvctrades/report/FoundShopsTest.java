package com.minecraftworks.pvctrades.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;

class FoundShopsTest {
    private static final Position SALMONE = new Position(-178, 99, 131, Position.OVERWORLD);
    private static final Position DUDER = new Position(-116, 65, 116, Position.OVERWORLD);

    private static FoundShops.Shop shop(Position place, FoundShops.Kind kind, long at) {
        return new FoundShops.Shop(place, place.y() + 2.5, "Alessio Salmone", kind, at);
    }

    private static FoundShops.Kind kind(FoundShops found, Position place) {
        FoundShops.Shop shop = found.at(place);
        return shop == null ? FoundShops.Kind.SPOTTED : shop.kind();
    }

    @Test
    void tellsTheShopkeepersAnswerWithoutOffers() {
        assertTrue(FoundShops.isNoOffersMessage("This shop currently has no offers. Check again later!"));
        assertFalse(FoundShops.isNoOffersMessage("You don't have enough emeralds."));
    }

    @Test
    void aSpottedShopTakesItsLatestAnswerAndSeeingItAgainChangesNothing() {
        FoundShops found = new FoundShops();

        assertTrue(found.found(shop(SALMONE, FoundShops.Kind.SPOTTED, 1)));
        assertFalse(found.found(shop(SALMONE, FoundShops.Kind.SPOTTED, 2)));
        assertTrue(found.found(shop(SALMONE, FoundShops.Kind.NO_OFFERS, 3)));
        assertFalse(found.found(shop(SALMONE, FoundShops.Kind.SPOTTED, 4)));
        assertEquals(FoundShops.Kind.NO_OFFERS, kind(found, SALMONE));
        assertTrue(found.found(shop(SALMONE, FoundShops.Kind.TRADES, 5)));
        assertTrue(found.found(shop(SALMONE, FoundShops.Kind.NO_OFFERS, 6)));

        assertEquals(1, found.shops().size());
        assertEquals(FoundShops.Kind.NO_OFFERS, kind(found, SALMONE));
        assertEquals(1, found.shops().getFirst().foundAt());
    }

    @Test
    void aShopkeeperABlockAwayIsAnotherShopAsInARowOfStalls() {
        FoundShops found = new FoundShops();
        Position nextStall = new Position(-177, 99, 131, Position.OVERWORLD);

        found.found(shop(SALMONE, FoundShops.Kind.SPOTTED, 1));
        found.found(shop(nextStall, FoundShops.Kind.SPOTTED, 2));

        assertEquals(2, found.shops().size());
        assertEquals(nextStall, Objects.requireNonNull(found.at(nextStall)).place());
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
    void forgetsAShopOnlyOnceItsShopkeeperIsMissingLookAfterLook() {
        FoundShops found = new FoundShops();
        found.found(shop(SALMONE, FoundShops.Kind.NO_OFFERS, 1));
        FoundShops.Shop salmone = found.shops().getFirst();

        for (int i = 1; i < FoundShops.GONE_AFTER; i++) {
            assertFalse(found.looked(salmone, false));
        }
        assertFalse(found.looked(salmone, true));
        for (int i = 1; i < FoundShops.GONE_AFTER; i++) {
            assertFalse(found.looked(salmone, false));
        }
        assertTrue(found.looked(salmone, false));
        assertNull(found.at(SALMONE));
    }

    @Test
    void theGameTestStartsWithoutFoundShops() {
        FoundShops found = new FoundShops();
        found.found(shop(SALMONE, FoundShops.Kind.NO_OFFERS, 1));

        assertTrue(found.clear());
        assertTrue(found.shops().isEmpty());
        assertFalse(found.clear());
    }

    @Test
    void givesThoseOfThePlayersWorldOnlyNearestFirst() {
        FoundShops found = new FoundShops();
        Position netherShop = new Position(-20, 70, 15, Position.NETHER);
        found.found(shop(SALMONE, FoundShops.Kind.TRADES, 1));
        found.found(shop(DUDER, FoundShops.Kind.NO_OFFERS, 2));
        found.found(shop(new Position(0, 64, 0, Position.END), FoundShops.Kind.TRADES, 3));
        found.found(shop(netherShop, FoundShops.Kind.TRADES, 4));

        List<FoundShops.Shop> fromSpawn = found.nearest(new Position(-120, 65, 115, Position.OVERWORLD));
        List<FoundShops.Shop> fromNether = found.nearest(new Position(-22, 70, 16, Position.NETHER));

        assertEquals(
                List.of(DUDER, SALMONE),
                fromSpawn.stream().map(FoundShops.Shop::place).toList());
        assertEquals(
                List.of(netherShop),
                fromNether.stream().map(FoundShops.Shop::place).toList());
    }

    @Test
    void checksPresenceInThePlayersOwnWorldsBlocksNotNetherScaled() {
        FoundShops found = new FoundShops();
        Position nearNether = new Position(849, 7, -2656, Position.NETHER);
        Position farNether = new Position(849, 7, -2645, Position.NETHER);
        Position roofNether = new Position(849, 120, -2662, Position.NETHER);
        found.found(shop(nearNether, FoundShops.Kind.SPOTTED, 1));
        found.found(shop(farNether, FoundShops.Kind.SPOTTED, 2));
        found.found(shop(roofNether, FoundShops.Kind.SPOTTED, 3));
        found.found(shop(new Position(849, 7, -2662, Position.OVERWORLD), FoundShops.Kind.SPOTTED, 4));

        // 6 blocks away in the Nether: 48 in overworld blocks, still well within 16 Nether blocks
        Position player = new Position(849, 7, -2662, Position.NETHER);
        assertEquals(
                List.of(nearNether),
                found.within(player, 16).stream().map(FoundShops.Shop::place).toList());
    }

    @Test
    void readsBackWhatItWroteAndSkipsWhatItCannotRead() {
        FoundShops found = new FoundShops();
        found.found(shop(SALMONE, FoundShops.Kind.SPOTTED, 7));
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
