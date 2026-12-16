package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
    /** The side of the columns {@link #near} looks in, blocks. */
    static final int CELL = 16;

    private static final int CELL_SHIFT = 4;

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
    /** The frames' JSON as made for a save, kept for the next while the frame stays (a save wrote thousands). */
    private final IdentityHashMap<Frame, JsonObject> json = new IdentityHashMap<>();
    /**
     * The frames' keys by world and column of {@link #CELL} × {@link #CELL} blocks, and the order they came in: {@link
     * #near} looks at the frames around, not at all of them (thousands, every second).
     */
    private final Map<String, Map<Long, Set<String>>> cells = new HashMap<>();

    private final Map<String, Long> order = new HashMap<>();
    private long added;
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
            put(frame);
            return true;
        }
        put(frame);
        revision++;
        if (frames.size() > MAX) {
            frames.values().stream()
                    .min(Comparator.comparingLong(Frame::lastSeen))
                    .ifPresent(oldest -> remove(oldest.key()));
        }
        return true;
    }

    private void put(Frame frame) {
        String key = frame.key();
        Frame replaced = frames.put(key, frame);
        if (replaced != null) {
            // The same place: the same cell, and its first place in the order
            json.remove(replaced);
            return;
        }
        order.put(key, added++);
        cells.computeIfAbsent(frame.world(), world -> new HashMap<>())
                .computeIfAbsent(cell(frame.x(), frame.z()), at -> new HashSet<>())
                .add(key);
    }

    private @Nullable Frame remove(String key) {
        Frame removed = frames.remove(key);
        if (removed == null) {
            return null;
        }
        json.remove(removed);
        order.remove(key);
        Map<Long, Set<String>> world = cells.get(removed.world());
        long at = cell(removed.x(), removed.z());
        Set<String> keys = world == null ? null : world.get(at);
        if (world != null && keys != null) {
            keys.remove(key);
            if (keys.isEmpty()) {
                world.remove(at);
            }
        }
        return removed;
    }

    /** A remembered frame was seen empty, holding something else, or not at all where it hung. */
    public boolean forget(String world, int x, int y, int z, String facing) {
        if (remove(key(world, x, y, z, facing)) == null) {
            return false;
        }
        revision++;
        return true;
    }

    /** Whether it remembers the frame. */
    public boolean has(String world, int x, int y, int z, String facing) {
        return frames.containsKey(key(world, x, y, z, facing));
    }

    /** The frames of a world within {@code radius} blocks (on each axis) of a place, in the order they came. */
    public List<Frame> near(String world, double x, double y, double z, double radius) {
        Map<Long, Set<String>> inWorld = cells.getOrDefault(world, Map.of());
        // A block's middle is half a block from its corner: one block more covers every frame that may be near
        int fromX = (int) Math.floor(x - radius - 1) >> CELL_SHIFT;
        int toX = (int) Math.floor(x + radius + 1) >> CELL_SHIFT;
        int fromZ = (int) Math.floor(z - radius - 1) >> CELL_SHIFT;
        int toZ = (int) Math.floor(z + radius + 1) >> CELL_SHIFT;
        List<String> keys = new ArrayList<>();
        if ((long) (toX - fromX + 1) * (toZ - fromZ + 1) > inWorld.size()) {
            // Fewer columns hold frames than the place spans
            inWorld.forEach((at, inCell) -> {
                int cellX = (int) (at >> Integer.SIZE);
                int cellZ = (int) (long) at;
                if (cellX >= fromX && cellX <= toX && cellZ >= fromZ && cellZ <= toZ) {
                    keys.addAll(inCell);
                }
            });
        } else {
            for (int cellX = fromX; cellX <= toX; cellX++) {
                for (int cellZ = fromZ; cellZ <= toZ; cellZ++) {
                    keys.addAll(inWorld.getOrDefault(cellKey(cellX, cellZ), Set.of()));
                }
            }
        }
        keys.sort(Comparator.comparingLong(key -> order.getOrDefault(key, 0L)));
        List<Frame> near = new ArrayList<>();
        for (String key : keys) {
            Frame frame = frames.get(key);
            if (frame != null
                    && Math.abs(frame.x() + 0.5 - x) <= radius
                    && Math.abs(frame.y() + 0.5 - y) <= radius
                    && Math.abs(frame.z() + 0.5 - z) <= radius) {
                near.add(frame);
            }
        }
        return near;
    }

    private static long cell(int x, int z) {
        return cellKey(x >> CELL_SHIFT, z >> CELL_SHIFT);
    }

    private static long cellKey(int cellX, int cellZ) {
        return ((long) cellX << Integer.SIZE) | (cellZ & 0xFFFF_FFFFL);
    }

    /** Counts the changes of frames and maps (not of sightings): a different number means the walls may differ. */
    public long revision() {
        return revision;
    }

    public int size() {
        return frames.size();
    }

    /** The frames for the index; each frame's object is the same until it changes, never to be changed by the caller. */
    JsonArray toJson() {
        JsonArray list = new JsonArray();
        for (Frame frame : frames.values()) {
            list.add(json.computeIfAbsent(frame, FrameMemory::frameJson));
        }
        return list;
    }

    private static JsonObject frameJson(Frame frame) {
        JsonObject made = new JsonObject();
        made.addProperty("world", frame.world());
        made.addProperty("x", frame.x());
        made.addProperty("y", frame.y());
        made.addProperty("z", frame.z());
        made.addProperty("facing", frame.facing());
        made.addProperty("rotation", frame.rotation());
        made.addProperty("hash", frame.hash());
        made.addProperty("map", frame.mapId());
        made.addProperty("name", frame.name());
        made.addProperty("last", frame.lastSeen());
        return made;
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
                put(frame);
            } catch (RuntimeException e) {
                // Skipped: it is seen again
            }
        }
    }
}
