package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * An item frame's block where a picture or larger picture hangs: a place the website lists as where it can be seen
 * (docs/sync-protocol.md, "Places", in the web repository).
 */
public record MapPlace(int x, int y, int z, String world) {
    public MapPlace {
        world = Position.worldId(world);
    }

    /** A place this close (blocks, on each axis, same world) to one already known is that place. */
    public static final int NEAR_BLOCKS = 8;

    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

    /** A frame's place; {@code null} for a picture seen in the inventory or a trade window. */
    public static @Nullable MapPlace of(Picture.Seen seen) {
        return seen.kind() == Picture.Kind.FRAME ? new MapPlace(seen.x(), seen.y(), seen.z(), seen.world()) : null;
    }

    /** Whether it is within {@link #NEAR_BLOCKS} of another on every axis, in the same world. */
    public boolean isNear(MapPlace other) {
        return world.equals(other.world)
                && Math.abs(x - other.x) <= NEAR_BLOCKS
                && Math.abs(y - other.y) <= NEAR_BLOCKS
                && Math.abs(z - other.z) <= NEAR_BLOCKS;
    }

    /** Whether it is near any of the places. */
    public boolean isNearAny(Iterable<MapPlace> places) {
        for (MapPlace place : places) {
            if (isNear(place)) {
                return true;
            }
        }
        return false;
    }

    /** {@code { x, y, z, world }}, as the protocol sends a place. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("x", x);
        json.addProperty("y", Math.clamp(y, MIN_Y, MAX_Y));
        json.addProperty("z", z);
        json.addProperty("world", world);
        return json;
    }

    static MapPlace fromJson(JsonObject json) {
        return new MapPlace(
                json.get("x").getAsInt(),
                json.get("y").getAsInt(),
                json.get("z").getAsInt(),
                json.get("world").getAsString());
    }

    /** Most places remembered per picture; the website keeps 10, the newest. */
    static final int MAX_REMEMBERED = 32;

    /** Remembers a reported place: it replaces those near it, and the oldest go past {@link #MAX_REMEMBERED}. */
    static void remember(List<MapPlace> places, MapPlace place) {
        places.removeIf(place::isNear);
        places.add(place);
        while (places.size() > MAX_REMEMBERED) {
            places.removeFirst();
        }
    }

    static JsonArray toJson(List<MapPlace> places) {
        JsonArray list = new JsonArray();
        places.forEach(place -> list.add(place.toJson()));
        return list;
    }

    /** The places of a cache file; none for a file of before places. */
    static List<MapPlace> listFromJson(@Nullable JsonElement element) {
        List<MapPlace> places = new ArrayList<>();
        if (element != null && element.isJsonArray()) {
            for (JsonElement place : element.getAsJsonArray()) {
                places.add(fromJson(place.getAsJsonObject()));
            }
        }
        return places;
    }
}
