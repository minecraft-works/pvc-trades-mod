package com.minecraftworks.pvctrades.bookmark;

import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * A personal synced bookmark (sync collection {@code bookmarks}): block position, world, optional label, emissive hex
 * colour, creation time and optional web-managed {@code disabled} flag.
 */
public record Bookmark(
        String id, int x, int y, int z, String world, String label, String color, long addedAt, boolean disabled) {
    public static final String COLLECTION = "bookmarks";
    /** Within this distance (blocks), a bookmark appears at its projected 3D position; beyond it, on the top bar. */
    public static final int NEAR_DISTANCE = 128;
    /** Longest label the sync Worker accepts (MAX_BOOKMARK_LABEL_CHARS). */
    public static final int MAX_LABEL_CHARS = 80;

    private static final int WORLD_BORDER = 30_000_000;
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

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
        if (Math.abs(x) > WORLD_BORDER || Math.abs(z) > WORLD_BORDER || y < MIN_Y || y > MAX_Y || addedAt < 1) {
            return null;
        }
        String color = BookmarkColors.normalize(rawColor);
        if (color == null) {
            return null;
        }
        String rawLabel = text(object, "label");
        String label = rawLabel == null ? "" : rawLabel.trim();
        if (label.length() > MAX_LABEL_CHARS) {
            label = label.substring(0, MAX_LABEL_CHARS);
        }
        boolean disabled = flag(object, "disabled");
        return new Bookmark(id, x, y, z, Position.worldId(rawWorld), label, color, addedAt, disabled);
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
        return object;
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
