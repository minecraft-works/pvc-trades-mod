package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * The item frames with locked maps the player passed, so a wall whose frames came in over several looks is still
 * one wall: by world, block and facing, with the map's picture, id, name and the frame's rotation. A frame seen empty,
 * holding something else, or gone is forgotten. At most {@link #MAX} (the ones seen longest ago go). Used on one
 * thread.
 */
public final class FrameMemory {
    /** Most frames remembered. */
    public static final int MAX = 4_096;
    /** A frame's last sighting is updated at most this often, so a wall in view doesn't change the cache file. */
    static final long LAST_SEEN_STEP_MS = 60_000;

    /**
     * A frame with a locked map.
     *
     * @param facing where it faces: {@code north}, {@code south}, {@code east}, {@code west}, {@code up}, {@code down}
     * @param rotation the frame's rotation (0–7)
     * @param hash its map's picture
     * @param name its map's custom name, empty for none
     */
    public record Frame(
            String world,
            int x,
            int y,
            int z,
            String facing,
            int rotation,
            String hash,
            int mapId,
            String name,
            long lastSeen) {
        String key() {
            return FrameMemory.key(world, x, y, z, facing);
        }

        /** The same frame with the same map, however long ago it was seen. */
        boolean sameAs(Frame other) {
            return rotation == other.rotation
                    && mapId == other.mapId
                    && hash.equals(other.hash)
                    && name.equals(other.name);
        }

        /** As the wall finder reads frames. */
        public PieceDetector.Frame toDetector() {
            return new PieceDetector.Frame(x, y, z, facing, hash, false, rotation, name, mapId);
        }
    }

    private final Map<String, Frame> frames = new LinkedHashMap<>();
    private long revision;

    static String key(String world, int x, int y, int z, String facing) {
        return world + "/" + x + "/" + y + "/" + z + "/" + facing;
    }

    /**
     * A frame seen now.
     *
     * @return whether the cache file should be saved: a new frame or another map, or a sighting a while after the last
     */
    public boolean see(Frame frame) {
        Frame known = frames.get(frame.key());
        if (known != null && known.sameAs(frame)) {
            if (frame.lastSeen() - known.lastSeen() < LAST_SEEN_STEP_MS) {
                return false;
            }
            frames.put(frame.key(), frame);
            return true;
        }
        frames.put(frame.key(), frame);
        revision++;
        if (frames.size() > MAX) {
            frames.values().stream()
                    .min(Comparator.comparingLong(Frame::lastSeen))
                    .ifPresent(oldest -> frames.remove(oldest.key()));
        }
        return true;
    }

    /** A remembered frame was seen empty, holding something else, or not at all where it hung. */
    public boolean forget(String world, int x, int y, int z, String facing) {
        boolean removed = frames.remove(key(world, x, y, z, facing)) != null;
        if (removed) {
            revision++;
        }
        return removed;
    }

    /** Whether it remembers the frame. */
    public boolean has(String world, int x, int y, int z, String facing) {
        return frames.containsKey(key(world, x, y, z, facing));
    }

    /** The frames of a world within {@code radius} blocks (on each axis) of a place. */
    public List<Frame> near(String world, double x, double y, double z, double radius) {
        List<Frame> near = new ArrayList<>();
        for (Frame frame : frames.values()) {
            if (frame.world().equals(world)
                    && Math.abs(frame.x() + 0.5 - x) <= radius
                    && Math.abs(frame.y() + 0.5 - y) <= radius
                    && Math.abs(frame.z() + 0.5 - z) <= radius) {
                near.add(frame);
            }
        }
        return near;
    }

    /** Counts the changes of frames and maps (not of sightings): a different number means the walls may differ. */
    public long revision() {
        return revision;
    }

    public int size() {
        return frames.size();
    }

    JsonArray toJson() {
        JsonArray list = new JsonArray();
        for (Frame frame : frames.values()) {
            JsonObject json = new JsonObject();
            json.addProperty("world", frame.world());
            json.addProperty("x", frame.x());
            json.addProperty("y", frame.y());
            json.addProperty("z", frame.z());
            json.addProperty("facing", frame.facing());
            json.addProperty("rotation", frame.rotation());
            json.addProperty("hash", frame.hash());
            json.addProperty("map", frame.mapId());
            json.addProperty("name", frame.name());
            json.addProperty("last", frame.lastSeen());
            list.add(json);
        }
        return list;
    }

    /** Reads the frames of a cache file; a file of before frames has none, an unreadable frame is skipped. */
    void load(@Nullable JsonElement element) {
        if (element == null || !element.isJsonArray()) {
            return;
        }
        for (JsonElement entry : element.getAsJsonArray()) {
            try {
                JsonObject json = entry.getAsJsonObject();
                Frame frame = new Frame(
                        Position.worldId(json.get("world").getAsString()),
                        json.get("x").getAsInt(),
                        json.get("y").getAsInt(),
                        json.get("z").getAsInt(),
                        json.get("facing").getAsString(),
                        json.get("rotation").getAsInt(),
                        json.get("hash").getAsString(),
                        json.get("map").getAsInt(),
                        json.get("name").getAsString(),
                        json.get("last").getAsLong());
                frames.put(frame.key(), frame);
            } catch (RuntimeException e) {
                // Skipped: it is seen again
            }
        }
    }
}
