package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.deals.ShopDeals;

/**
 * How a {@link MapArtCache}'s pictures are linked to the listed shops' items: exactly by the map ids trade windows
 * offered, or by name. Used on the client thread, through the cache.
 */
final class MapArtLinks {
    /** Most map ids remembered from trade windows. */
    static final int MAX_OFFERED = 20_000;

    /** Map id → the listed shop's item a trade window offered it as. */
    private final Map<Integer, Link> offered = new LinkedHashMap<>();

    private final MapArtPictures pictures;
    private final LongConsumer changed;

    /** @param changed told of every change, with the clock */
    MapArtLinks(MapArtPictures pictures, LongConsumer changed) {
        this.pictures = pictures;
        this.changed = changed;
    }

    /** See {@link MapArtCache#offer}. */
    void offer(int mapId, Link link, long now) {
        if (!link.equals(offered.get(mapId))) {
            offered.remove(mapId);
            offered.put(mapId, link);
            while (offered.size() > MAX_OFFERED) {
                offered.remove(offered.keySet().iterator().next());
            }
            changed.accept(now);
        }
        Picture picture = pictures.byMapId(mapId);
        if (picture != null && !link.equals(picture.link())) {
            pictures.link(picture, link, now);
        }
    }

    /** The listed shop's item a trade window offered a map id as, or {@code null}. */
    @Nullable Link offered(int mapId) {
        return offered.get(mapId);
    }

    /** See {@link MapArtCache#linkByName(List, long)}; {@code null} hashes: every picture. */
    List<Picture> byName(List<ShopDeals.Shop> shops, @Nullable Collection<String> hashes, long now) {
        List<Picture> linked = new ArrayList<>();
        if (shops.isEmpty()) {
            return linked;
        }
        Collection<Picture> candidates = hashes == null ? pictures.all() : some(hashes);
        // Every picture: the shops by map name first (pictures times shops was thousands times thousands)
        MapArtLinker.Names names = hashes == null ? new MapArtLinker.Names(shops) : null;
        for (Picture picture : candidates) {
            Link current = picture.link();
            if (picture.state() == Picture.State.FORGOTTEN
                    || (current != null && current.source() != Link.Source.NAME)) {
                continue;
            }
            Link link = names == null
                    ? MapArtLinker.byName(shops, picture.seen().place(), picture.name())
                    : names.byName(picture.seen().place(), picture.name());
            if (link != null && !link.equals(current)) {
                pictures.link(picture, link, now);
                linked.add(picture);
            }
        }
        return linked;
    }

    private List<Picture> some(Collection<String> hashes) {
        List<Picture> some = new ArrayList<>();
        for (String hash : hashes) {
            Picture picture = pictures.picture(hash);
            if (picture != null) {
                some.add(picture);
            }
        }
        return some;
    }

    JsonArray toJson() {
        JsonArray maps = new JsonArray();
        for (Map.Entry<Integer, Link> entry : offered.entrySet()) {
            JsonObject map = entry.getValue().toJson();
            map.addProperty("id", entry.getKey());
            maps.add(map);
        }
        return maps;
    }

    void load(@Nullable JsonArray maps) {
        if (maps == null) {
            return;
        }
        for (JsonElement element : maps) {
            Link link = Link.fromJson(element);
            if (link != null) {
                offered.put(element.getAsJsonObject().get("id").getAsInt(), link);
            }
        }
    }
}
