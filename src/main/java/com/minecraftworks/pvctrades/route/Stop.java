package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/**
 * A stop of the route: a cart entry ({@code { q, t }}) and its trade key.
 *
 * @param key      the trade key, an opaque id
 * @param quantity how many times the trade is bought
 */
public record Stop(
        String key,
        int quantity,
        Position place,
        String result,
        int resultAmount,
        List<Cost> costs,
        @Nullable String shop,
        @Nullable String owner) {

    /** One item of the price. */
    public record Cost(String name, int amount) {}

    /** Reads a cart entry's value; {@code null} when it is not a valid one. */
    public static @Nullable Stop fromCart(String key, JsonElement value) {
        try {
            JsonObject cart = value.getAsJsonObject();
            JsonObject trade = cart.getAsJsonObject("t");
            List<Cost> costs = new ArrayList<>();
            for (JsonElement cost : trade.getAsJsonArray("costs")) {
                JsonObject item = cost.getAsJsonObject();
                costs.add(new Cost(
                        item.get("name").getAsString(), item.get("amount").getAsInt()));
            }
            Position place = new Position(
                    trade.get("x").getAsDouble(),
                    trade.get("y").getAsDouble(),
                    trade.get("z").getAsDouble(),
                    trade.get("world").getAsString());
            return new Stop(
                    key,
                    cart.get("q").getAsInt(),
                    place,
                    trade.get("result").getAsString(),
                    trade.get("resultAmount").getAsInt(),
                    List.copyOf(costs),
                    text(trade, "shop"),
                    text(trade, "owner"));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Who sells it: the owner, else the shop's name; {@code null} when neither is known. */
    public @Nullable String seller() {
        return owner != null ? owner : shop;
    }

    private static @Nullable String text(JsonObject json, String field) {
        JsonElement value = json.get(field);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }
}
