package com.minecraftworks.pvctrades.report;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * The shops the player found that the website didn't list: a shopkeeper the mod pointed out ({@link UnknownShopkeepers})
 * is spotted as soon as it is seen, and what it answers when used tells whether it is empty or has trades. They stay
 * marked with their distance, as a route stop is, whatever the website lists later (a shop added from the game, the
 * community mapper's weekly refresh), until their shopkeeper is gone from the server ({@link #looked}). Kept across games in {@code
 * config/pvctrades/found-shops.json}. Used on the client thread.
 */
public final class FoundShops {
    /** Most kept, a safety net: the oldest go first. */
    static final int MAX = 1000;
    /** Looks at a found shop's place without its shopkeeper before it counts as removed from the server. */
    static final int GONE_AFTER = 30;

    /** What is known of the shop. */
    public enum Kind {
        /** Seen, not used yet. */
        SPOTTED,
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
     * @param kind what is known of it
     * @param foundAt when it was first found (ms)
     */
    public record Shop(
            Position place, double markerY, @Nullable String name, Kind kind, long foundAt) {}

    /** The Shopkeepers plugin's answer from a shop without offers, as the trade server sends it. */
    private static final String NO_OFFERS_TEXT = "has no offers";

    private final List<Shop> shops = new ArrayList<>();
    /** How many looks in a row each found shop's shopkeeper was missing. */
    private final Map<Position, Integer> misses = new HashMap<>();

    /** Whether a chat line is a shopkeeper's answer that it has no offers. */
    public static boolean isNoOffersMessage(String text) {
        return text.contains(NO_OFFERS_TEXT);
    }

    /**
     * A shop was found: kept, replacing one at the same place. Its latest answer counts (empty, or with trades); seeing
     * it again changes nothing.
     *
     * @return whether the list changed
     */
    public boolean found(Shop shop) {
        Shop before = at(shop.place());
        if (before != null && shop.kind() == Kind.SPOTTED) {
            return false;
        }
        Shop kept = before == null
                ? shop
                : new Shop(
                        before.place(),
                        shop.markerY(),
                        shop.name() != null ? shop.name() : before.name(),
                        shop.kind(),
                        before.foundAt());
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

    /**
     * Whether two places are the same block: a found shop is its shopkeeper's block, as shopkeepers of a row of stalls
     * may stand a block apart.
     */
    private static boolean sameBlock(Position a, Position b) {
        return a.world().equals(b.world())
                && Math.floor(a.x()) == Math.floor(b.x())
                && Math.floor(a.y()) == Math.floor(b.y())
                && Math.floor(a.z()) == Math.floor(b.z());
    }

    /** The found shop at a shopkeeper's block, {@code null} for none. */
    public @Nullable Shop at(Position place) {
        for (Shop shop : shops) {
            if (sameBlock(shop.place(), place)) {
                return shop;
            }
        }
        return null;
    }

    /** Forgets them all, for the game test's start; the player can't (only a shopkeeper gone forgets its shop). */
    public boolean clear() {
        boolean any = !shops.isEmpty();
        shops.clear();
        misses.clear();
        return any;
    }

    /**
     * A look at a found shop's place, the player near and its chunk loaded, so the server sends its shopkeeper: whether
     * one stands there. A shop whose shopkeeper is missing {@link #GONE_AFTER} looks in a row was removed from the
     * server, and is forgotten.
     *
     * @return whether the shop was forgotten
     */
    public boolean looked(Shop shop, boolean present) {
        if (present) {
            misses.remove(shop.place());
            return false;
        }
        int missed = misses.merge(shop.place(), 1, Integer::sum);
        if (missed < GONE_AFTER) {
            return false;
        }
        misses.remove(shop.place());
        return shops.remove(shop);
    }

    public List<Shop> shops() {
        return List.copyOf(shops);
    }

    /** The found shops in the player's world, nearest first: another dimension's are never shown. */
    public List<Shop> nearest(Position player) {
        return shops.stream()
                .filter(shop -> shop.place().world().equals(player.world()))
                .sorted(Comparator.comparingDouble(shop -> worldDistance(shop.place(), player)))
                .toList();
    }

    /**
     * The found shops in the player's world within {@code maxDistance} blocks horizontally and vertically, in that
     * world's own blocks (never scaled ×8 in the Nether): close enough that the server sends their shopkeeper.
     */
    public List<Shop> within(Position player, double maxDistance) {
        List<Shop> result = new ArrayList<>();
        for (Shop shop : shops) {
            Position place = shop.place();
            if (place.world().equals(player.world())
                    && worldDistance(place, player) <= maxDistance
                    && Math.abs(place.y() - player.y()) <= maxDistance) {
                result.add(shop);
            }
        }
        return result;
    }

    private static double worldDistance(Position a, Position b) {
        return Math.hypot(a.x() - b.x(), a.z() - b.z());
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
