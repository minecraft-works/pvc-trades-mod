package com.minecraftworks.pvctrades.bookmark;

import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * A personal synced bookmark (sync collection {@code bookmarks}): block position, world, optional label, emissive hex
 * colour, creation time, optional web-managed {@code disabled} flag, and optional linked Overworld/Nether portal
 * coordinate.
 */
public record Bookmark(
        String id,
        int x,
        int y,
        int z,
        String world,
        String label,
        String color,
        long addedAt,
        boolean disabled,
        @Nullable Linked linked) {
    public static final String COLLECTION = "bookmarks";
    /** Within this distance (blocks), a bookmark appears at its projected 3D position; beyond it, on the top bar. */
    public static final int NEAR_DISTANCE = 128;
    /** Longest label the sync Worker accepts (MAX_BOOKMARK_LABEL_CHARS). */
    public static final int MAX_LABEL_CHARS = 80;

    private static final int WORLD_BORDER = 30_000_000;
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

    /** Optional linked coordinate in the opposite dimension (Overworld ↔ Nether). */
    public record Linked(int x, int y, int z, String world) {
        public JsonObject toJson() {
            JsonObject object = new JsonObject();
            object.addProperty("x", x);
            object.addProperty("y", y);
            object.addProperty("z", z);
            object.addProperty("world", world);
            return object;
        }
    }

    /** Resolved coordinate of a bookmark in a given dimension (either its primary or its linked portal point). */
    public record Point(int x, int y, int z, String world, boolean linked) {
        public double distanceFrom(double px, double pz) {
            return Math.hypot(x + 0.5 - px, z + 0.5 - pz);
        }

        public boolean isNear(double px, double pz) {
            return distanceFrom(px, pz) <= NEAR_DISTANCE;
        }
    }

    /** Convenience constructor for bookmarks without a linked coordinate. */
    public Bookmark(
            String id, int x, int y, int z, String world, String label, String color, long addedAt, boolean disabled) {
        this(id, x, y, z, world, label, color, addedAt, disabled, null);
    }

    /** Opposite dimension that can be linked to {@code world} (Overworld ↔ Nether), or {@code null} for the End. */
    public static @Nullable String linkedWorldFor(String world) {
        if ("overworld".equals(world)) {
            return "the_nether";
        }
        if ("the_nether".equals(world)) {
            return "overworld";
        }
        return null;
    }

    /** Parses a bookmark entry value, or returns {@code null} if invalid. */
    public static @Nullable Bookmark read(String id, JsonElement element) {
        if (id.isEmpty() || !element.isJsonObject()) {
            return null;
        }
        JsonObject object = element.getAsJsonObject();
        Integer x = whole(object, "x");
        Integer y = whole(object, "y");
        Integer z = whole(object, "z");
        String rawWorld = text(object, "world");
        String rawColor = text(object, "color");
        Long addedAt = wholeLong(object, "addedAt");
        if (x == null || y == null || z == null || rawWorld == null || rawColor == null || addedAt == null) {
            return null;
        }
        if (!inBounds(x, y, z) || addedAt < 1) {
            return null;
        }
        String color = BookmarkColors.normalize(rawColor);
        if (color == null) {
            return null;
        }
        String world = Position.worldId(rawWorld);
        String rawLabel = text(object, "label");
        String label = rawLabel == null ? "" : rawLabel.trim();
        if (label.length() > MAX_LABEL_CHARS) {
            label = label.substring(0, MAX_LABEL_CHARS);
        }
        boolean disabled = flag(object, "disabled");
        Linked linked = readLinked(object.get("linked"), world);
        return new Bookmark(id, x, y, z, world, label, color, addedAt, disabled, linked);
    }

    /** Serializes this bookmark into a sync entry value matching {@code sync-value-bookmarks.schema.json}. */
    public JsonObject toJson() {
        JsonObject object = new JsonObject();
        object.addProperty("x", x);
        object.addProperty("y", y);
        object.addProperty("z", z);
        object.addProperty("world", world);
        if (!label.isEmpty()) {
            object.addProperty("label", label);
        }
        object.addProperty("color", color.toLowerCase(Locale.ROOT));
        object.addProperty("addedAt", addedAt);
        if (disabled) {
            object.addProperty("disabled", true);
        }
        if (linked != null) {
            object.add("linked", linked.toJson());
        }
        return object;
    }

    /** Returns a copy of this bookmark with an updated linked coordinate. */
    public Bookmark withLinked(@Nullable Linked nextLinked) {
        return new Bookmark(id, x, y, z, world, label, color, addedAt, disabled, nextLinked);
    }

    /** Resolves this bookmark's coordinate in {@code targetWorld}, or {@code null} if it has none there. */
    public @Nullable Point coordsInWorld(String targetWorld) {
        if (world.equals(targetWorld)) {
            return new Point(x, y, z, world, false);
        }
        if (linked != null && linked.world().equals(targetWorld)) {
            return new Point(linked.x(), linked.y(), linked.z(), linked.world(), true);
        }
        return null;
    }

    /** Label if set, otherwise {@code "x, y, z"}. */
    public String displayLabel() {
        return label.isEmpty() ? x + ", " + y + ", " + z : label;
    }

    /** 24-bit RGB colour (0x00RRGGBB). */
    public int rgb() {
        return Integer.parseInt(color.substring(1), 16);
    }

    /** Full-opacity ARGB colour (0xFFRRGGBB). */
    public int argb() {
        return 0xFF000000 | rgb();
    }

    /** Horizontal distance in blocks from a player position in the same world. */
    public double distanceFrom(double px, double pz) {
        return Math.hypot(x + 0.5 - px, z + 0.5 - pz);
    }

    /** Whether this bookmark is within {@link #NEAR_DISTANCE} blocks horizontally. */
    public boolean isNear(double px, double pz) {
        return distanceFrom(px, pz) <= NEAR_DISTANCE;
    }

    private static boolean inBounds(int x, int y, int z) {
        return Math.abs(x) <= WORLD_BORDER && Math.abs(z) <= WORLD_BORDER && y >= MIN_Y && y <= MAX_Y;
    }

    private static @Nullable Linked readLinked(@Nullable JsonElement element, String primaryWorld) {
        String expected = linkedWorldFor(primaryWorld);
        if (expected == null || element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject object = element.getAsJsonObject();
        Integer lx = whole(object, "x");
        Integer ly = whole(object, "y");
        Integer lz = whole(object, "z");
        String rawWorld = text(object, "world");
        if (lx == null || ly == null || lz == null || rawWorld == null || !inBounds(lx, ly, lz)) {
            return null;
        }
        String linkedWorld = Position.worldId(rawWorld);
        return expected.equals(linkedWorld) ? new Linked(lx, ly, lz, linkedWorld) : null;
    }

    private static @Nullable Integer whole(JsonObject object, String field) {
        Long value = wholeLong(object, field);
        return value != null && value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? value.intValue() : null;
    }

    private static @Nullable Long wholeLong(JsonObject object, String field) {
        JsonElement value = object.get(field);
        if (value == null
                || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        double number = value.getAsDouble();
        return number == Math.rint(number) && Double.isFinite(number) ? (long) number : null;
    }

    private static @Nullable String text(JsonObject object, String field) {
        JsonElement value = object.get(field);
        return value != null
                        && value.isJsonPrimitive()
                        && value.getAsJsonPrimitive().isString()
                ? value.getAsString()
                : null;
    }

    private static boolean flag(JsonObject object, String field) {
        JsonElement value = object.get(field);
        return value != null
                && value.isJsonPrimitive()
                && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean();
    }
}
