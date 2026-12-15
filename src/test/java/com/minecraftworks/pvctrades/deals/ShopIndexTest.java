package com.minecraftworks.pvctrades.deals;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

class ShopIndexTest {
    private static ShopDeals.Shop shop(double x, double y, double z, String world) {
        ShopDeals.Offer offer =
                new ShopDeals.Offer("Elytra", 1, List.of(new Stop.Cost("Diamond", 2)), 3, -12, true, false, null, null);
        return new ShopDeals.Shop(new Position(x, y, z, world), null, "Ann", List.of(offer));
    }

    @Test
    void findsWhatLookingAtEveryShopFinds() {
        Random random = new Random(7);
        List<ShopDeals.Shop> shops = new ArrayList<>();
        for (int i = 0; i < 2_000; i++) {
            String world = i % 10 == 0 ? Position.NETHER : Position.OVERWORLD;
            shops.add(shop(random.nextInt(400) - 200, 60 + random.nextInt(20), random.nextInt(400) - 200, world));
        }
        // Shops as near as each other: the document's order decides, as without the index
        shops.add(shop(5, 64, 0, Position.OVERWORLD));
        shops.add(shop(-5, 64, 0, Position.OVERWORLD));
        ShopIndex index = new ShopIndex(shops);

        for (int i = 0; i < 200; i++) {
            Position player = new Position(
                    random.nextDouble() * 400 - 200,
                    64,
                    random.nextDouble() * 400 - 200,
                    i % 4 == 0 ? Position.NETHER : Position.OVERWORLD);
            assertEquals(DealText.nearby(shops, player, 24, 8), index.nearby(player, 24, 8), player.toString());
        }
        Position between = new Position(0.5, 64, 0.5, Position.OVERWORLD);
        assertEquals(DealText.nearby(shops, between, 6, 8), index.nearby(between, 6, 8));
        assertEquals(List.of(), index.nearby(new Position(0, 64, 0, Position.END), 24, 8));
    }

    @Test
    void aShopJustInsideTheRadiusOnACellsEdgeIsFound() {
        // 16 blocks east of a cell's edge, measured from the block's middle: 15.5 + 0.5
        ShopDeals.Shop edge = shop(31, 64, 0, Position.OVERWORLD);
        ShopIndex index = new ShopIndex(List.of(edge));

        assertEquals(
                1,
                index.nearby(new Position(15.5, 64, 0.5, Position.OVERWORLD), 16, 8)
                        .size());
        assertEquals(
                0,
                index.nearby(new Position(15.4, 64, 0.5, Position.OVERWORLD), 16, 8)
                        .size());
        assertEquals(
                1,
                index.nearby(new Position(47.5, 64, 0.5, Position.OVERWORLD), 16, 8)
                        .size());
    }
}
