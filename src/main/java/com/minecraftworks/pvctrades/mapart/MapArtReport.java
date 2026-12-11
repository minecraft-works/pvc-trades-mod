package com.minecraftworks.pvctrades.mapart;

import java.util.Base64;
import java.util.Locale;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/**
 * One picture: the body of the sync Worker's {@code POST /map-art} (docs/sync-protocol.md in the web repository).
 * Its link to a listed shop's item is optional; where it was seen and its name always go with it.
 */
public final class MapArtReport {
    private static final int MAX_NAME = 128;
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

    private final @Nullable Link link;
    private final int mapId;
    private final String name;
    private final Picture.Seen seen;
    private final byte[] colors;

    /**
     * @param link the shop's item (at the shop deals' place of the shop), or {@code null} to send it on its own
     * @param mapId the map id
     * @param name the map's own custom name, empty for none
     * @param seen where the player saw it
     * @param colors the 16,384 colour indices
     */
    public MapArtReport(@Nullable Link link, int mapId, String name, Picture.Seen seen, byte[] colors) {
        if (!MapColors.isPicture(colors)) {
            throw new IllegalArgumentException("Not a map art picture");
        }
        this.link = link;
        this.mapId = mapId;
        this.name = name;
        this.seen = seen;
        this.colors = colors.clone();
    }

    /** Where it was seen, as sent. */
    public Picture.Seen seen() {
        return seen;
    }

    /** The picture of the cache with its link now, or without one. */
    public static MapArtReport of(Picture picture, @Nullable Link link, byte[] colors) {
        return new MapArtReport(link, picture.mapId(), picture.name(), picture.seen(), colors);
    }

    /** The request body: the link's fields all or none, {@code part} and {@code parts} only for a bundle. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        Link item = link;
        if (item != null) {
            json.addProperty("x", item.x());
            json.addProperty("y", Math.clamp(item.y(), MIN_Y, MAX_Y));
            json.addProperty("z", item.z());
            json.addProperty("world", item.world());
            JsonObject sold = new JsonObject();
            sold.addProperty("type", item.type());
            sold.addProperty("name", cut(item.name()));
            json.add("item", sold);
            Integer part = item.part();
            Integer parts = item.parts();
            if (item.isBundle() && part != null && parts != null) {
                json.addProperty("part", Math.clamp(part, 0, Link.MAX_PARTS - 1));
                json.addProperty("parts", Math.clamp(parts, part + 1, Link.MAX_PARTS));
            }
        }
        json.addProperty("name", cut(name.strip()));
        JsonObject where = new JsonObject();
        where.addProperty("x", seen.x());
        where.addProperty("y", Math.clamp(seen.y(), MIN_Y, MAX_Y));
        where.addProperty("z", seen.z());
        where.addProperty("world", seen.world());
        where.addProperty("kind", seen.kind().name().toLowerCase(Locale.ROOT));
        json.add("seen", where);
        JsonObject map = new JsonObject();
        map.addProperty("id", mapId);
        map.addProperty("colors", Base64.getEncoder().encodeToString(MapColors.deflate(colors)));
        json.add("map", map);
        return json;
    }

    private static String cut(String text) {
        return text.length() <= MAX_NAME ? text : text.substring(0, MAX_NAME);
    }
}
