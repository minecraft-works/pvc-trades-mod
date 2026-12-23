package com.minecraftworks.pvctrades.deals;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * The shop deals document of the history Worker's {@code GET /shop-deals}, version 1
 * (docs/shop-deals.md in minecraft-works/pvc-trades). Unknown fields are ignored;
 * an invalid shop or offer is skipped.
 *
 * @param at    the snapshot it was made from (unix seconds); 0 before the first one
 * @param shops every shop with a tradable offer
 * @param closed the places of the other shops (nothing tradable); empty in documents from before
 */
public record ShopDeals(long at, List<Shop> shops, List<Position> closed) {
    public static final int VERSION = 1;
    public static final ShopDeals EMPTY = new ShopDeals(0, List.of());

    /** A document without closed shops. */
    public ShopDeals(long at, List<Shop> shops) {
        this(at, shops, List.of());
    }

    /** A shop and its offers. */
    public record Shop(
            Position place, @Nullable String name, @Nullable String owner, List<Offer> offers) {
        /** Who sells there: the owner, else the shop's name tag. */
        public @Nullable String seller() {
            return owner != null ? owner : name;
        }
    }

    /**
     * One offer.
     *
     * @param stock    items in stock; {@code null} when unlimited (admin shops)
     * @param deal     Deal % (negative is cheaper than usual); {@code null} when there is none
     * @param good     {@code true} a good deal, {@code false} a bad one, {@code null} neutral
     * @param estimate a thin market: an estimate, never a deal
     * @param type     the item as the shop feed writes it ({@code FILLED_MAP}); {@code null} when not given
     * @param name     its custom name as the feed writes it; {@code null} for none
     */
    public record Offer(
            String item,
            int amount,
            List<Stop.Cost> costs,
            @Nullable Integer stock,
            @Nullable Integer deal,
            @Nullable Boolean good,
            boolean estimate,
            @Nullable String type,
            @Nullable String name) {}

    /**
     * Reads a document.
     *
     * @throws IllegalArgumentException when it is not JSON or another version
     */
    public static ShopDeals parse(String json) {
        JsonObject root;
        try {
            root = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Not a shop deals document", e);
        }
        JsonElement version = root.get("v");
        if (version == null || !version.isJsonPrimitive() || version.getAsInt() != VERSION) {
            throw new IllegalArgumentException("Shop deals version " + version);
        }
        List<Shop> shops = new ArrayList<>();
        JsonElement list = root.get("shops");
        if (list != null && list.isJsonArray()) {
            for (JsonElement shop : list.getAsJsonArray()) {
                Shop parsed = shop(shop);
                if (parsed != null) {
                    shops.add(parsed);
                }
            }
        }
        JsonElement at = root.get("at");
        return new ShopDeals(
                at == null || !at.isJsonPrimitive() ? 0 : at.getAsLong(),
                List.copyOf(shops),
                places(root.get("closed")));
    }

    /** The valid places of a list; anything else is skipped. */
    private static List<Position> places(@Nullable JsonElement list) {
        if (list == null || !list.isJsonArray()) {
            return List.of();
        }
        List<Position> places = new ArrayList<>();
        for (JsonElement element : list.getAsJsonArray()) {
            Position place = validPlace(element);
            if (place != null) {
                places.add(place);
            }
        }
        return List.copyOf(places);
    }

    private static @Nullable Position validPlace(JsonElement element) {
        try {
            return place(element.getAsJsonObject());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Position place(JsonObject json) {
        return new Position(
                json.get("x").getAsInt(),
                json.get("y").getAsInt(),
                json.get("z").getAsInt(),
                json.get("world").getAsString());
    }

    private static @Nullable Shop shop(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            Position place = place(json);
            List<Offer> offers = new ArrayList<>();
            for (JsonElement offer : json.getAsJsonArray("offers")) {
                Offer parsed = offer(offer);
                if (parsed != null) {
                    offers.add(parsed);
                }
            }
            return offers.isEmpty()
                    ? null
                    : new Shop(place, text(json, "shop"), text(json, "owner"), List.copyOf(offers));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable Offer offer(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            List<Stop.Cost> costs = new ArrayList<>();
            JsonArray costList = json.getAsJsonArray("costs");
            for (JsonElement cost : costList) {
                JsonObject item = cost.getAsJsonObject();
                costs.add(new Stop.Cost(
                        item.get("name").getAsString(), item.get("amount").getAsInt()));
            }
            JsonElement good = json.get("good");
            JsonElement estimate = json.get("estimate");
            return new Offer(
                    json.get("item").getAsString(),
                    json.get("amount").getAsInt(),
                    List.copyOf(costs),
                    number(json, "stock"),
                    number(json, "deal"),
                    (good == null || good.isJsonNull()) ? null : good.getAsBoolean(),
                    estimate != null && !estimate.isJsonNull() && estimate.getAsBoolean(),
                    text(json, "type"),
                    text(json, "name"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable Integer number(JsonObject json, String field) {
        JsonElement value = json.get(field);
        return value == null || value.isJsonNull() ? null : value.getAsInt();
    }

    private static @Nullable String text(JsonObject json, String field) {
        JsonElement value = json.get(field);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }
}
