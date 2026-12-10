package com.minecraftworks.pvctrades.mapart;

import java.util.Base64;

import com.google.gson.JsonObject;

/**
 * One picture for a listed shop's item: the body of the sync Worker's {@code POST /map-art}
 * (docs/sync-protocol.md in the web repository).
 */
public final class MapArtReport {
    private final Link link;
    private final int mapId;
    private final byte[] colors;

    /**
     * @param link the shop's item (the shop deals' place of the shop)
     * @param mapId the map id
     * @param colors the 16,384 colour indices
     */
    public MapArtReport(Link link, int mapId, byte[] colors) {
        if (!MapColors.isPicture(colors)) {
            throw new IllegalArgumentException("Not a map art picture");
        }
        this.link = link;
        this.mapId = mapId;
        this.colors = colors.clone();
    }

    /** The request body; {@code part} and {@code parts} only for a bundle. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("x", link.x());
        json.addProperty("y", link.y());
        json.addProperty("z", link.z());
        json.addProperty("world", link.world());
        JsonObject item = new JsonObject();
        item.addProperty("type", link.type());
        item.addProperty("name", link.name());
        json.add("item", item);
        Integer part = link.part();
        Integer parts = link.parts();
        if (link.isBundle() && part != null && parts != null) {
            json.addProperty("part", Math.clamp(part, 0, Link.MAX_PARTS - 1));
            json.addProperty("parts", Math.clamp(parts, part + 1, Link.MAX_PARTS));
        }
        JsonObject map = new JsonObject();
        map.addProperty("id", mapId);
        map.addProperty("colors", Base64.getEncoder().encodeToString(MapColors.deflate(colors)));
        json.add("map", map);
        return json;
    }
}
