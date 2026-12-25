package com.minecraftworks.pvctrades.report;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.deals.KnownShops;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The shops the player found that the website doesn't list: a marked shopkeeper ({@link UnknownShopkeepers}) that
 * opened a trade window, or answered that it has no offers. They stay marked with their distance, as a route stop is,
 * until the website lists them or the player adds them; kept across games in {@code config/pvctrades/found-shops.json}.
 * Used on the client thread.
 */
public final class FoundShops {
    /** Most kept: the oldest go first. */
    static final int MAX = 100;

    /** What the shopkeeper did when used. */
    public enum Kind {
        /** Opened a trade window. */
        TRADES,
        /** Said it has no offers (the Shopkeepers plugin's "This shop currently has no offers"). */
        NO_OFFERS
    }

    /**
     * A found shop.
     *
     * @param place the shopkeeper's block
     * @param markerY the height of its marker: over the shopkeeper's head
     * @param name its name tag; {@code null} for none
     * @param kind what it did when used
     * @param foundAt when (ms)
     */
    public record Shop(
            Position place, double markerY, @Nullable String name, Kind kind, long foundAt) {}

    /** The Shopkeepers plugin's answer from a shop without offers, as the trade server sends it. */
    private static final String NO_OFFERS_TEXT = "has no offers";

    private final List<Shop> shops = new ArrayList<>();

    /** Whether a chat line is a shopkeeper's answer that it has no offers. */
    public static boolean isNoOffersMessage(String text) {
        return text.contains(NO_OFFERS_TEXT);
    }

    /**
     * A shop was found: kept, replacing one at the same place; a shop that once opened a trade window stays one.
     *
     * @return whether the list changed
     */
    public boolean found(Shop shop) {
        Shop before = at(shop.place());
        Kind kind = before != null && before.kind() == Kind.TRADES ? Kind.TRADES : shop.kind();
        Shop kept = new Shop(shop.place(), shop.markerY(), shop.name(), kind, shop.foundAt());
        if (kept.equals(before)) {
            return false;
        }
        if (before != null) {
            shops.remove(before);
        }
        shops.add(kept);
        if (shops.size() > MAX) {
            shops.sort(Comparator.comparingLong(Shop::foundAt));
            shops.subList(0, shops.size() - MAX).clear();
        }
        return true;
    }

    /** The found shop at a shopkeeper's place, {@code null} for none. */
    public @Nullable Shop at(Position place) {
        for (Shop shop : shops) {
            if (KnownShops.samePlace(shop.place(), place)) {
                return shop;
            }
        }
        return null;
    }

    /** Forgets the shop at a place (the player added it); returns whether there was one. */
    public boolean forget(Position place) {
        return shops.removeIf(shop -> KnownShops.samePlace(shop.place(), place));
    }

    /** Forgets the shops the website now lists; returns whether there were any. */
    public boolean forgetKnown(KnownShops known) {
        return shops.removeIf(shop -> known.knows(shop.place()));
    }

    /** Forgets them all; returns whether there were any. */
    public boolean clear() {
        boolean any = !shops.isEmpty();
        shops.clear();
        return any;
    }

    public List<Shop> shops() {
        return List.copyOf(shops);
    }

    /**
     * The nearest found shops that can be reached from a world (the Nether's scaled to the overworld and back, none to
     * or from the End), nearest first.
     */
    public List<Shop> nearest(Position player, int max) {
        return shops.stream()
                .filter(shop -> shop.place().in(player.world()) != null)
                .sorted(Comparator.comparingDouble(shop -> shop.place().distanceTo(player)))
                .limit(max)
                .toList();
    }

    /** The file's JSON. */
    public String toJson() {
        JsonArray list = new JsonArray();
        for (Shop shop : shops) {
            JsonObject json = new JsonObject();
            json.addProperty("x", (int) Math.floor(shop.place().x()));
            json.addProperty("y", (int) Math.floor(shop.place().y()));
            json.addProperty("z", (int) Math.floor(shop.place().z()));
            json.addProperty("world", shop.place().world());
            json.addProperty("markerY", shop.markerY());
            if (shop.name() != null) {
                json.addProperty("name", shop.name());
            }
            json.addProperty("kind", shop.kind().name());
            json.addProperty("foundAt", shop.foundAt());
            list.add(json);
        }
        JsonObject root = new JsonObject();
        root.add("shops", list);
        return root.toString();
    }

    /** Reads the file's JSON; a shop it can't read is skipped, and anything else gives none. */
    public static FoundShops parse(String json) {
        FoundShops found = new FoundShops();
        JsonElement list;
        try {
            list = JsonParser.parseString(json).getAsJsonObject().get("shops");
        } catch (RuntimeException e) {
            return found;
        }
        if (list == null || !list.isJsonArray()) {
            return found;
        }
        for (JsonElement element : list.getAsJsonArray()) {
            Shop shop = shop(element);
            if (shop != null) {
                found.found(shop);
            }
        }
        return found;
    }

    private static @Nullable Shop shop(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            JsonElement name = json.get("name");
            return new Shop(
                    new Position(
                            json.get("x").getAsInt(),
                            json.get("y").getAsInt(),
                            json.get("z").getAsInt(),
                            json.get("world").getAsString()),
                    json.get("markerY").getAsDouble(),
                    name == null || name.isJsonNull() ? null : name.getAsString(),
                    Kind.valueOf(json.get("kind").getAsString()),
                    json.get("foundAt").getAsLong());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
