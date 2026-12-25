package com.minecraftworks.pvctrades.report;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

class ShopUpdateTest {
    private static final ShopReport.Item DIAMONDS = item("DIAMOND", "", 4);
    private static final ShopReport.Item EMERALDS = item("EMERALD", "", 8);
    private static final ShopReport.Item TOTEM = item("TOTEM_OF_UNDYING", "", 1);
    private static final ShopReport.Item CERTIFICATE = item("BOOK", "Playtime Certificate", 1);

    private static ShopReport.Item item(String type, String name, int amount) {
        return new ShopReport.Item(type, name, List.of(), Map.of(), amount);
    }

    private static ShopReport.Trade trade(ShopReport.Item result, ShopReport.Item... costs) {
        return new ShopReport.Trade(List.of(costs), result);
    }

    private static ShopDeals.Offer offer(String type, int amount, int... costs) {
        List<Stop.Cost> asked = Arrays.stream(costs)
                .mapToObj(cost -> new Stop.Cost("Diamond", cost))
                .toList();
        return new ShopDeals.Offer(type, amount, asked, null, null, null, false, type, null);
    }

    @Test
    void knowsTheServersShopsByTheirOwner() {
        Position place = new Position(0, 64, 0, Position.OVERWORLD);

        assertTrue(ShopUpdate.isAdmin(new ShopDeals.Shop(place, "Totems", "Server Admins", List.of())));
        assertFalse(ShopUpdate.isAdmin(new ShopDeals.Shop(place, "Wings", "Ann", List.of())));
    }

    @Test
    void theSameTradesNeedNoUpdateWhateverTheirOrderOrTwice() {
        List<ShopDeals.Offer> listed = List.of(offer("TOTEM_OF_UNDYING", 1, 4), offer("EMERALD", 8, 4));

        assertFalse(ShopUpdate.differs(
                List.of(trade(EMERALDS, DIAMONDS), trade(TOTEM, DIAMONDS), trade(TOTEM, DIAMONDS)), listed));
    }

    @Test
    void aNewTradeAnotherPriceOrATradeGoneNeedAnUpdate() {
        List<ShopDeals.Offer> listed = List.of(offer("TOTEM_OF_UNDYING", 1, 4));

        assertTrue(ShopUpdate.differs(List.of(trade(TOTEM, DIAMONDS), trade(EMERALDS, DIAMONDS)), listed));
        assertTrue(ShopUpdate.differs(List.of(trade(TOTEM, item("DIAMOND", "", 5))), listed));
        assertTrue(ShopUpdate.differs(
                List.of(trade(EMERALDS, DIAMONDS)), List.of(offer("TOTEM_OF_UNDYING", 1, 4), offer("EMERALD", 8, 4))));
    }

    @Test
    void anItemTheWebsiteRenamesMatchesByItsAmounts() {
        List<ShopDeals.Offer> listed = List.of(offer("PLAYTIME_CERTIFICATE", 1, 4));

        assertFalse(ShopUpdate.differs(List.of(trade(CERTIFICATE, DIAMONDS)), listed));
        assertTrue(ShopUpdate.differs(List.of(trade(item("BOOK", "", 1), DIAMONDS)), listed));
    }

    @Test
    void anEmptyWindowSaysNothing() {
        assertFalse(ShopUpdate.differs(List.of(), List.of(offer("TOTEM_OF_UNDYING", 1, 4))));
        assertFalse(ShopUpdate.differs(List.of(trade(TOTEM)), List.of(offer("TOTEM_OF_UNDYING", 1, 4))));
    }
}
