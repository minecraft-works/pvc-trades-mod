package com.minecraftworks.pvctrades.deals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

class DealTextTest {
    private static final ShopDeals DEALS = ShopDeals.parse(ShopDealsTest.example());
    private static final ShopDeals.Shop WINGS = DEALS.shops().getFirst();

    private static ShopDeals.Shop shopAt(int x, int y, int z, String world) {
        return new ShopDeals.Shop(new Position(x, y, z, world), null, null, WINGS.offers());
    }

    @Test
    void picksTheNearbyShopsInThePlayersWorldNearestFirst() {
        ShopDeals.Shop far = shopAt(20, 64, 0, Position.OVERWORLD);
        ShopDeals.Shop near = shopAt(5, 64, 0, Position.OVERWORLD);
        ShopDeals.Shop tooFar = shopAt(40, 64, 0, Position.OVERWORLD);
        ShopDeals.Shop otherFloor = shopAt(2, 90, 0, Position.OVERWORLD);
        ShopDeals.Shop nether = shopAt(1, 64, 0, Position.NETHER);
        Position player = new Position(0.5, 64, 0.5, Position.OVERWORLD);

        List<DealText.Nearby> nearby = DealText.nearby(List.of(far, near, tooFar, otherFloor, nether), player, 24, 8);

        assertEquals(
                List.of(near, far), nearby.stream().map(DealText.Nearby::shop).toList());
        assertEquals(5, nearby.getFirst().distance(), 1e-9);
        assertEquals(1, DealText.nearby(List.of(far, near), player, 24, 1).size());
    }

    @Test
    void picksOnlyTheShopkeeperTheCrosshairIsOn() {
        Position eye = new Position(0.5, 65.62, 0.5, Position.OVERWORLD);
        Position east = new Position(1, 0, 0, Position.OVERWORLD);
        DealText.Nearby ahead = new DealText.Nearby(shopAt(9, 64, 0, Position.OVERWORLD), 9);
        DealText.Nearby behindIt = new DealText.Nearby(shopAt(14, 64, 0, Position.OVERWORLD), 14);
        // Like the screenshot: 9 blocks away, a block and a half aside and two up, close to the crosshair on screen
        DealText.Nearby aside = new DealText.Nearby(shopAt(9, 66, 2, Position.OVERWORLD), 9);
        DealText.Nearby behindPlayer = new DealText.Nearby(shopAt(-6, 64, 0, Position.OVERWORLD), 6);

        assertEquals(ahead, DealText.lookedAt(List.of(behindIt, aside, ahead, behindPlayer), eye, east));
        assertEquals(behindIt, DealText.lookedAt(List.of(behindIt, aside), eye, east));
        assertNull(DealText.lookedAt(List.of(aside, behindPlayer), eye, east));
        assertNull(DealText.lookedAt(List.of(ahead), eye, new Position(1, 0.5, 0, Position.OVERWORLD)));
        assertEquals(ahead, DealText.lookedAt(List.of(ahead), eye, new Position(1, -0.1, 0.02, Position.OVERWORLD)));
        assertNull(DealText.lookedAt(List.of(ahead), eye, new Position(0, 0, 1, Position.OVERWORLD)));
    }

    @Test
    void highlightsTheBestGoodDealOrElseTheFirstOffer() {
        assertEquals("Elytra", DealText.highlight(WINGS).item());
        assertEquals(-18, DealText.highlight(WINGS).deal());
        ShopDeals.Shop admin = DEALS.shops().get(1);
        assertEquals("Blaze rod", DealText.highlight(admin).item());
    }

    @Test
    void wordsOffersAsTheWebAppDoes() {
        List<ShopDeals.Offer> offers = WINGS.offers();

        assertEquals("1× Elytra", DealText.item(offers.getFirst()));
        assertEquals("12× Diamond block", DealText.price(offers.getFirst()));
        assertEquals("1× Diamond + 8× Emerald", DealText.price(offers.get(2)));
        assertEquals("−18%", DealText.deal(offers.getFirst()));
        assertEquals("≈+3%", DealText.deal(offers.get(1)));
        assertEquals("", DealText.deal(offers.get(2)));
        assertEquals("±0%", DealText.deal(DEALS.shops().get(1).offers().getFirst()));
        assertEquals("4 left", DealText.stock(offers.getFirst()));
        assertEquals("", DealText.stock(DEALS.shops().get(1).offers().getFirst()));
        assertEquals("Ann · 6 m", DealText.header(WINGS, 6.4));
        assertEquals("Shop · 10 m", DealText.header(shopAt(0, 0, 0, Position.OVERWORLD), 10));
        assertEquals(
                new Stop.Cost("Diamond block", 12), offers.getFirst().costs().getFirst());
    }
}
