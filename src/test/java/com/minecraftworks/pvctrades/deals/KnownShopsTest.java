package com.minecraftworks.pvctrades.deals;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;

class KnownShopsTest {
    private static final ShopDeals.Shop BIMBUS =
            new ShopDeals.Shop(new Position(-355, 98, 54, Position.OVERWORLD), "Bimbus", null, List.of());

    @Test
    void knowsAShopkeeperWithinABlockOrTwoInHeightInTheSameWorld() {
        KnownShops known = new KnownShops(new ShopDeals(1, List.of(BIMBUS)));

        assertTrue(known.knows(new Position(-356, 100, 55, Position.OVERWORLD)));
        assertTrue(known.knows(new Position(-354.2, 96.5, 53.9, Position.OVERWORLD)));
        assertFalse(known.knows(new Position(-353, 98, 54, Position.OVERWORLD)));
        assertFalse(known.knows(new Position(-355, 101, 54, Position.OVERWORLD)));
        assertFalse(known.knows(new Position(-355, 98, 54, Position.NETHER)));
    }

    @Test
    void knowsTheClosedShopsToo() {
        Position closed = new Position(10, 64, -3, Position.NETHER);
        KnownShops known = new KnownShops(new ShopDeals(1, List.of(BIMBUS), List.of(closed)));

        assertTrue(known.knows(closed));
        assertTrue(known.knows(new Position(-355, 98, 54, Position.OVERWORLD)));
        assertFalse(KnownShops.NONE.knows(closed));
    }

    @Test
    void twoPlacesAreTheSameShopkeepersWithinABlockOrTwoInHeight() {
        Position place = new Position(-355, 98, 54, Position.OVERWORLD);

        assertTrue(KnownShops.samePlace(place, new Position(-356, 100, 55, Position.OVERWORLD)));
        assertFalse(KnownShops.samePlace(place, new Position(-353, 98, 54, Position.OVERWORLD)));
        assertFalse(KnownShops.samePlace(place, new Position(-355, 98, 54, Position.NETHER)));
    }
}
