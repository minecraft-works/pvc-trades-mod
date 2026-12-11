package com.minecraftworks.pvctrades.mapart;

import com.google.gson.JsonObject;

/**
 * A larger picture: the body of the sync Worker's {@code POST /map-art/piece} (docs/sync-protocol.md in the web
 * repository). Its maps go first, each with {@code POST /map-art}.
 */
public final class MapArtPieceReport {
    private static final int MAX_NAME = 128;
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

    private final Piece.Layout layout;
    private final String name;
    private final Picture.Seen seen;

    /**
     * @param name the name its maps carry most, empty for none
     * @param seen the top-left frame's block
     */
    public MapArtPieceReport(Piece.Layout layout, String name, Picture.Seen seen) {
        if (layout.maps() < PieceDetector.MIN_MAPS) {
            throw new IllegalArgumentException("A larger picture has at least two maps");
        }
        this.layout = layout;
        this.name = name;
        this.seen = seen;
    }

    /** The top-left frame's block, as sent. */
    public Picture.Seen seen() {
        return seen;
    }

    public static MapArtPieceReport of(Piece piece) {
        return new MapArtPieceReport(piece.layout(), piece.name(), piece.seen());
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        String plain = name.strip();
        json.addProperty("name", plain.length() <= MAX_NAME ? plain : plain.substring(0, MAX_NAME));
        JsonObject where = new JsonObject();
        where.addProperty("x", seen.x());
        where.addProperty("y", Math.clamp(seen.y(), MIN_Y, MAX_Y));
        where.addProperty("z", seen.z());
        where.addProperty("world", seen.world());
        json.add("seen", where);
        JsonObject grid = layout.toJson();
        json.add("width", grid.get("width"));
        json.add("height", grid.get("height"));
        json.add("cells", grid.get("cells"));
        return json;
    }
}
