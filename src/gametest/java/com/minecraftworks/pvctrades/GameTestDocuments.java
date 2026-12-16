package com.minecraftworks.pvctrades;

import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/** The documents the game tests hand to the mod as its servers would send them. */
final class GameTestDocuments {
    private GameTestDocuments() {}

    /** The server's welcome with a cart of two trades and the route through them (docs/sync-protocol.md). */
    static String welcome(Position near, Position far) {
        JsonArray entries = new JsonArray();
        entries.add(entry("cart", GameTestWorld.NEAR, cart(near, "Elytra", "Ann", "Diamond", 3)));
        entries.add(entry(
                "cart",
                GameTestWorld.FAR,
                cart(far, "Blaze Rod", "Bob the Very Long Shop Owner Name", "Emerald block", 864)));
        JsonObject plan = new JsonObject();
        JsonArray order = new JsonArray();
        order.add(GameTestWorld.NEAR);
        order.add(GameTestWorld.FAR);
        plan.add("order", order);
        plan.addProperty("at", 1);
        entries.add(entry("route", "plan", plan));

        JsonObject welcome = new JsonObject();
        welcome.addProperty("type", "welcome");
        welcome.addProperty("deviceId", "gametest");
        welcome.addProperty("rev", 1);
        welcome.addProperty("full", true);
        welcome.add("applied", new JsonArray());
        welcome.addProperty("watchers", 0);
        welcome.add("entries", entries);
        return welcome.toString();
    }

    /** A server's {@code changes} message that ticks a stop off, or unticks it ({@code progress}). */
    static String progress(long rev, String key, boolean collected) {
        JsonObject entry = new JsonObject();
        entry.addProperty("c", "progress");
        entry.addProperty("k", key);
        if (collected) {
            entry.addProperty("v", true);
        }
        JsonArray entries = new JsonArray();
        entries.add(entry);
        JsonObject changes = new JsonObject();
        changes.addProperty("type", "changes");
        changes.addProperty("rev", rev);
        changes.add("entries", entries);
        return changes.toString();
    }

    /** The server's count of the other devices connected: web pages that watch the player. */
    static String watchers(int count) {
        JsonObject watchers = new JsonObject();
        watchers.addProperty("type", "watchers");
        watchers.addProperty("count", count);
        return watchers.toString();
    }

    /** A shop deals document (docs/shop-deals.md in the web app) with one shop of three offers. */
    static String shopDeals(Position place) {
        JsonArray offers = new JsonArray();
        offers.add(offer("Elytra", 1, "Diamond block", 12, -18, true));
        offers.add(offer("Mending book", 1, "Emerald", 40, 35, false));
        offers.add(offer("Phantom membrane", 16, "Diamond", 1, null, null));
        JsonObject map = offer("Shelf", 1, "Diamond block", 1, null, null);
        map.addProperty("type", "FILLED_MAP");
        map.addProperty("name", "Shelf");
        offers.add(map);
        JsonArray shops = new JsonArray();
        shops.add(shop(place, "Ann", offers));
        JsonObject document = new JsonObject();
        document.addProperty("v", 1);
        document.addProperty("at", 1);
        document.add("shops", shops);
        return document.toString();
    }

    /**
     * A welcome whose cart has a trade at each of these places ({@code stop-0}, {@code stop-1}…, the plan in that
     * order) and a web page watching (presence is sent), replacing what was synced before.
     */
    static String routeWelcome(List<Position> stops) {
        JsonArray entries = new JsonArray();
        JsonArray order = new JsonArray();
        for (int i = 0; i < stops.size(); i++) {
            entries.add(entry("cart", "stop-" + i, cart(stops.get(i), "Elytra", "Shop " + i, "Diamond", 3 + i)));
            order.add("stop-" + i);
        }
        JsonObject plan = new JsonObject();
        plan.add("order", order);
        plan.addProperty("at", 2);
        entries.add(entry("route", "plan", plan));

        JsonObject welcome = new JsonObject();
        welcome.addProperty("type", "welcome");
        welcome.addProperty("deviceId", "gametest");
        welcome.addProperty("rev", 2);
        welcome.addProperty("full", true);
        welcome.add("applied", new JsonArray());
        welcome.addProperty("watchers", 1);
        welcome.add("entries", entries);
        return welcome.toString();
    }

    /** A shop deals document with a shop of three offers at each of these places. */
    static String manyShopDeals(List<Position> places) {
        JsonArray shops = new JsonArray();
        for (int i = 0; i < places.size(); i++) {
            JsonArray offers = new JsonArray();
            offers.add(offer("Elytra", 1, "Diamond block", 10 + i % 7, -(i % 40), true));
            offers.add(offer("Mending book", 1, "Emerald", 20 + i % 30, i % 50, false));
            offers.add(offer("Phantom membrane", 16, "Diamond", 1, null, null));
            shops.add(shop(places.get(i), "Owner " + i, offers));
        }
        JsonObject document = new JsonObject();
        document.addProperty("v", 1);
        document.addProperty("at", 2);
        document.add("shops", shops);
        return document.toString();
    }

    private static JsonObject shop(Position place, String owner, JsonArray offers) {
        JsonObject shop = new JsonObject();
        shop.addProperty("x", (int) place.x());
        shop.addProperty("y", (int) place.y());
        shop.addProperty("z", (int) place.z());
        shop.addProperty("world", place.world());
        shop.addProperty("owner", owner);
        shop.add("offers", offers);
        return shop;
    }

    private static JsonObject offer(
            String item, int amount, String cost, int price, @Nullable Integer deal, @Nullable Boolean good) {
        JsonObject costItem = new JsonObject();
        costItem.addProperty("name", cost);
        costItem.addProperty("amount", price);
        JsonArray costs = new JsonArray();
        costs.add(costItem);
        JsonObject offer = new JsonObject();
        offer.addProperty("item", item);
        offer.addProperty("amount", amount);
        offer.add("costs", costs);
        offer.addProperty("stock", 5);
        if (deal != null) {
            offer.addProperty("deal", deal);
        }
        if (good != null) {
            offer.addProperty("good", good);
        }
        return offer;
    }

    private static JsonObject entry(String collection, String key, JsonObject value) {
        JsonObject entry = new JsonObject();
        entry.addProperty("c", collection);
        entry.addProperty("k", key);
        entry.add("v", value);
        return entry;
    }

    private static JsonObject cart(Position place, String result, String owner, String costName, int costAmount) {
        JsonObject cost = new JsonObject();
        cost.addProperty("name", costName);
        cost.addProperty("amount", costAmount);
        JsonArray costs = new JsonArray();
        costs.add(cost);
        JsonObject trade = new JsonObject();
        trade.addProperty("x", (int) place.x());
        trade.addProperty("y", (int) place.y());
        trade.addProperty("z", (int) place.z());
        trade.addProperty("world", place.world());
        trade.addProperty("result", result);
        trade.addProperty("resultAmount", 1);
        trade.add("costs", costs);
        trade.addProperty("owner", owner);
        JsonObject cart = new JsonObject();
        cart.addProperty("q", 2);
        cart.add("t", trade);
        return cart;
    }
}
