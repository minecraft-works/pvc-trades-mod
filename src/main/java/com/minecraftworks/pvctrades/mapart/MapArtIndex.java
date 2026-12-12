package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * The website's map art, version 1: the history Worker's {@code GET /map-art} (docs/map-art.md in the web
 * repository). Unknown fields are ignored; an invalid shop, item or larger picture is skipped.
 *
 * @param shops every shop with published pictures linked to its items
 * @param gallery the hashes of every published picture, linked or not
 * @param pieces the larger pictures the website shows (also those laid out there by hand), by key, newest first
 */
public record MapArtIndex(List<Shop> shops, Set<String> gallery, Map<String, SitePiece> pieces) {
    public static final int VERSION = 1;
    public static final MapArtIndex EMPTY = new MapArtIndex(List.of(), Set.of(), Map.of());

    private static final long MS = 1_000;
    private static final int QUARTER_TURNS = 4;

    /**
     * A larger picture as the website shows it.
     *
     * @param key as the website gives it
     * @param name empty for none
     * @param layout its frames
     * @param seen the top-left frame's block, {@code null} when nobody said
     * @param at the day it was last sent, in milliseconds
     */
    public record SitePiece(String key, String name, Piece.Layout layout, Picture.@Nullable Seen seen, long at) {}

    /** A shop with pictures, at its place as the shop deals give it. */
    public record Shop(int x, int y, int z, String world, List<Item> items) {
        public Shop {
            world = Position.worldId(world);
        }
    }

    /**
     * Map art a shop sells.
     *
     * @param type {@code FILLED_MAP} or a bundle of any colour ({@code BUNDLE}, {@code RED_BUNDLE}…)
     * @param name custom name as the feed writes it, empty for none
     * @param pictures hashes; a bundle's in slot order with {@code null} for a slot nobody sent
     */
    public record Item(String type, String name, List<@Nullable String> pictures) {}

    /**
     * Reads an index.
     *
     * @throws IllegalArgumentException when it is not JSON or another version
     */
    public static MapArtIndex parse(String json) {
        JsonObject root;
        try {
            root = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Not a map art index", e);
        }
        JsonElement version = root.get("v");
        if (version == null || !version.isJsonPrimitive() || version.getAsInt() != VERSION) {
            throw new IllegalArgumentException("Map art index version " + version);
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
        Map<String, SitePiece> pieces = new LinkedHashMap<>();
        JsonElement walls = root.get("pieces");
        if (walls != null && walls.isJsonArray()) {
            for (JsonElement wall : walls.getAsJsonArray()) {
                SitePiece parsed = piece(wall);
                if (parsed != null) {
                    pieces.putIfAbsent(parsed.key(), parsed);
                }
            }
        }
        return new MapArtIndex(
                List.copyOf(shops), strings(root, "gallery", "hash"), Collections.unmodifiableMap(pieces));
    }

    /** A larger picture of the index; {@code null} when it can't be read. */
    private static @Nullable SitePiece piece(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            List<Piece.@Nullable Cell> cells = new ArrayList<>();
            for (JsonElement cell : json.getAsJsonArray("cells")) {
                if (cell.isJsonNull()) {
                    cells.add(null);
                    continue;
                }
                JsonArray pair = cell.getAsJsonArray();
                int rotation = pair.get(1).getAsInt();
                if (pair.size() != 2 || rotation < 0 || rotation >= QUARTER_TURNS) {
                    return null;
                }
                cells.add(new Piece.Cell(pair.get(0).getAsString(), rotation));
            }
            Piece.Layout layout = new Piece.Layout(
                    json.get("width").getAsInt(), json.get("height").getAsInt(), cells);
            if (layout.maps() == 0) {
                return null;
            }
            JsonElement name = json.get("name");
            JsonElement seen = json.get("seen");
            JsonElement at = json.get("at");
            return new SitePiece(
                    Objects.requireNonNull(json.get("key")).getAsString(),
                    name == null || name.isJsonNull() ? "" : name.getAsString(),
                    layout,
                    seen == null || !seen.isJsonObject() ? null : seen(seen.getAsJsonObject()),
                    at == null || !at.isJsonPrimitive() ? 0 : at.getAsLong() * MS);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Picture.Seen seen(JsonObject where) {
        return new Picture.Seen(
                Picture.Kind.FRAME,
                where.get("x").getAsInt(),
                where.get("y").getAsInt(),
                where.get("z").getAsInt(),
                where.get("world").getAsString());
    }

    /** A text field of every object in a list, e.g. the hashes of {@code gallery}. */
    private static Set<String> strings(JsonObject root, String list, String field) {
        Set<String> values = new LinkedHashSet<>();
        JsonElement entries = root.get(list);
        if (entries != null && entries.isJsonArray()) {
            for (JsonElement entry : entries.getAsJsonArray()) {
                JsonElement value =
                        entry.isJsonObject() ? entry.getAsJsonObject().get(field) : null;
                if (value != null && value.isJsonPrimitive()) {
                    values.add(value.getAsString());
                }
            }
        }
        return Collections.unmodifiableSet(values);
    }

    /** Whether the website shows the larger picture. */
    public boolean hasPiece(String key) {
        return pieces.containsKey(key);
    }

    /**
     * The website's larger picture that holds the most of these maps (the first on a tie), {@code null} when none holds
     * any.
     */
    public @Nullable SitePiece covering(Set<String> hashes) {
        SitePiece best = null;
        long most = 0;
        for (SitePiece piece : pieces.values()) {
            long shared =
                    piece.layout().hashes().stream().filter(hashes::contains).count();
            if (shared > most) {
                most = shared;
                best = piece;
            }
        }
        return best;
    }

    /** Whether the website's gallery shows the picture. */
    public boolean inGallery(String hash) {
        return gallery.contains(hash);
    }

    /** Whether the website shows this picture for the linked item (for a bundle: in its slot). */
    public boolean lists(Link link, String hash) {
        for (Shop shop : shops) {
            if (shop.x() != link.x()
                    || shop.y() != link.y()
                    || shop.z() != link.z()
                    || !shop.world().equals(link.world())) {
                continue;
            }
            for (Item item : shop.items()) {
                if (!item.type().equals(link.type()) || !item.name().equals(link.name())) {
                    continue;
                }
                Integer part = link.part();
                if (part == null
                        ? item.pictures().contains(hash)
                        : part < item.pictures().size()
                                && hash.equals(item.pictures().get(part))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static @Nullable Shop shop(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            List<Item> items = new ArrayList<>();
            for (JsonElement item : json.getAsJsonArray("items")) {
                Item parsed = item(item);
                if (parsed != null) {
                    items.add(parsed);
                }
            }
            return new Shop(
                    json.get("x").getAsInt(),
                    json.get("y").getAsInt(),
                    json.get("z").getAsInt(),
                    json.get("world").getAsString(),
                    List.copyOf(items));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static @Nullable Item item(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            JsonElement name = json.get("name");
            List<@Nullable String> pictures = new ArrayList<>();
            for (JsonElement hash : json.getAsJsonArray("pictures")) {
                pictures.add(hash.isJsonNull() ? null : hash.getAsString());
            }
            return new Item(
                    Objects.requireNonNull(json.get("type")).getAsString(),
                    name == null || name.isJsonNull() ? "" : name.getAsString(),
                    Collections.unmodifiableList(pictures));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
