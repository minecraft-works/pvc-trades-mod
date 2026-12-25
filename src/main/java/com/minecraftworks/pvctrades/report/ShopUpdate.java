package com.minecraftworks.pvctrades.report;

import java.util.List;

import com.minecraftworks.pvctrades.deals.ShopDeals;

/**
 * Whether a server shop the website lists needs an update from its trade window: its trades there differ from the shop
 * deals' (new trades, other prices, or trades gone). The website renames some items (its mapping rules: a "Playtime
 * Certificate" book is the item {@code PLAYTIME_CERTIFICATE}), so a trade matches loosely: the same amounts given and
 * paid, and the same item type, unless the window's item has a custom name. A trade twice in a window is listed once.
 */
public final class ShopUpdate {
    /** The owner of the server's shops in the shop deals ({@code ADMIN_SHOP_OWNER} in the web app). */
    static final String ADMIN_OWNER = "Server Admins";

    private ShopUpdate() {}

    /** Whether a listed shop is one of the server's, whose trades only the game can update. */
    public static boolean isAdmin(ShopDeals.Shop shop) {
        return ADMIN_OWNER.equals(shop.owner());
    }

    /**
     * Whether a trade window's trades differ from the listed ones.
     *
     * @param window the window's trades (those without a cost are left out, as a report leaves them out)
     * @param listed the shop deals' offers of the shop
     */
    public static boolean differs(List<ShopReport.Trade> window, List<ShopDeals.Offer> listed) {
        List<ShopReport.Trade> trades =
                window.stream().filter(trade -> !trade.costs().isEmpty()).toList();
        if (trades.isEmpty()) {
            return false;
        }
        for (ShopReport.Trade trade : trades) {
            if (listed.stream().noneMatch(offer -> matches(trade, offer))) {
                return true;
            }
        }
        for (ShopDeals.Offer offer : listed) {
            if (trades.stream().noneMatch(trade -> matches(trade, offer))) {
                return true;
            }
        }
        return false;
    }

    static boolean matches(ShopReport.Trade trade, ShopDeals.Offer offer) {
        ShopReport.Item result = trade.result();
        if (result.amount() != offer.amount()) {
            return false;
        }
        String type = offer.type();
        if (type != null && !type.equals(result.type()) && result.name().isEmpty()) {
            return false;
        }
        List<Integer> paid =
                trade.costs().stream().map(ShopReport.Item::amount).sorted().toList();
        List<Integer> asked =
                offer.costs().stream().map(cost -> cost.amount()).sorted().toList();
        return paid.equals(asked);
    }
}
