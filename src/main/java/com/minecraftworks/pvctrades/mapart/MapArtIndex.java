package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

/**
 * The website's map art, version 1: the history Worker's {@code GET /map-art} (docs/map-art.md in the web
 * repository). Unknown fields are ignored; an invalid shop or item is skipped.
 *
 * @param shops every shop with published pictures linked to its items
 * @param gallery the hashes of every published picture, linked or not
 * @param pieces the keys of the published larger pictures ({@link Piece.Layout#key()})
 */
public record MapArtIndex(List<Shop> shops, Set<String> gallery, Set<String> pieces) {
    public static final int VERSION = 1;
    public static final MapArtIndex EMPTY = new MapArtIndex(List.of(), Set.of(), Set.of());

    /** A shop with pictures, at its place as the shop deals give it. */
    public record Shop(int x, int y, int z, String world, List<Item> items) {}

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
        return new MapArtIndex(List.copyOf(shops), strings(root, "gallery", "hash"), strings(root, "pieces", "key"));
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
        return pieces.contains(key);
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
