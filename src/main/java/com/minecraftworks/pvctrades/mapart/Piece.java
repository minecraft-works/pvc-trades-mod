package com.minecraftworks.pvctrades.mapart;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/**
 * A larger picture: maps side by side in item frames on one wall (docs/map-art.md in the web repository). Known by
 * {@link Layout#key()}, so the same wall seen again is the same piece. Changed only through {@link MapArtCache}.
 */
public final class Piece {
    /** Most frames across or down. */
    public static final int MAX_SIDE = 16;

    private static final int QUARTER_TURNS = 4;

    /**
     * A map on the wall.
     *
     * @param hash its picture
     * @param rotation quarter turns clockwise in its frame, 0–3
     */
    public record Cell(String hash, int rotation) {}

    /**
     * The frames of a wall, row by row from the top left as seen facing it.
     *
     * @param cells {@code width × height} cells, {@code null} for a frame without a map
     */
    public record Layout(int width, int height, List<@Nullable Cell> cells) {
        public Layout {
            if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE || cells.size() != width * height) {
                throw new IllegalArgumentException("Not a piece of " + width + " × " + height);
            }
            cells = Collections.unmodifiableList(new ArrayList<>(cells));
        }

        /** SHA-256 (hex) of {@code <width>x<height>:} and the cells joined with "," as {@code <hash>/<rotation>} or "-". */
        public String key() {
            StringBuilder text =
                    new StringBuilder().append(width).append('x').append(height).append(':');
            for (int i = 0; i < cells.size(); i++) {
                Cell cell = cells.get(i);
                text.append(i == 0 ? "" : ",").append(cell == null ? "-" : cell.hash() + "/" + cell.rotation());
            }
            try {
                return HexFormat.of()
                        .formatHex(MessageDigest.getInstance("SHA-256")
                                .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("Every Java has SHA-256", e);
            }
        }

        /** Its maps' pictures, each once, in cell order. */
        public Set<String> hashes() {
            Set<String> hashes = new LinkedHashSet<>();
            for (Cell cell : cells) {
                if (cell != null) {
                    hashes.add(cell.hash());
                }
            }
            return hashes;
        }

        /** How many frames hold a map. */
        public int maps() {
            return (int) cells.stream().filter(cell -> cell != null).count();
        }

        /** e.g. "3 × 2 maps" */
        public String describe() {
            return width + " × " + height + " maps";
        }

        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("width", width);
            json.addProperty("height", height);
            JsonArray list = new JsonArray();
            for (Cell cell : cells) {
                if (cell == null) {
                    list.add(JsonNull.INSTANCE);
                } else {
                    JsonObject map = new JsonObject();
                    map.addProperty("hash", cell.hash());
                    map.addProperty("rotation", Math.floorMod(cell.rotation(), QUARTER_TURNS));
                    list.add(map);
                }
            }
            json.add("cells", list);
            return json;
        }

        static Layout fromJson(JsonObject json) {
            List<@Nullable Cell> cells = new ArrayList<>();
            for (JsonElement cell : json.getAsJsonArray("cells")) {
                if (cell.isJsonNull()) {
                    cells.add(null);
                } else {
                    JsonObject map = cell.getAsJsonObject();
                    cells.add(new Cell(
                            map.get("hash").getAsString(), map.get("rotation").getAsInt()));
                }
            }
            return new Layout(json.get("width").getAsInt(), json.get("height").getAsInt(), cells);
        }
    }

    private final Layout layout;
    private final String key;
    private String name;
    private Picture.Seen seen;
    private final long firstSeen;
    private long lastSeen;
    private Picture.State state = Picture.State.NEW;
    /** The website showed it and no longer does: removed or replaced there. */
    private boolean removedOnSite;
    /** The top-left frame places reported for it, oldest first. */
    private final List<MapPlace> places = new ArrayList<>();

    /** How a larger picture was found. */
    public enum Source {
        /** Its maps hang side by side on a wall. */
        FRAME,
        /** Its maps' names say where each goes ("Napoleon 1_0", "BIF Logo TR"). */
        NAME
    }

    private Source source = Source.FRAME;
    /** By names that say every place of its grid as laid out: it wins over a wall of the same maps. */
    private boolean namesDecide;

    Piece(Layout layout, String name, Picture.Seen seen, long firstSeen, Source source) {
        this(layout, name, seen, firstSeen);
        this.source = source;
    }

    Piece(Layout layout, String name, Picture.Seen seen, long firstSeen) {
        this.layout = layout;
        this.key = layout.key();
        this.name = name;
        this.seen = seen;
        this.firstSeen = firstSeen;
        this.lastSeen = firstSeen;
    }

    /** Whether its maps' names say every place of its layout ({@link Source#NAME} only). */
    public boolean namesDecide() {
        return namesDecide;
    }

    void setNamesDecide(boolean decide) {
        this.namesDecide = decide;
    }

    public Source source() {
        return source;
    }

    public Layout layout() {
        return layout;
    }

    public String key() {
        return key;
    }

    /** The name its maps carry most, empty for none. */
    public String name() {
        return name;
    }

    /** The top-left frame's block. */
    public Picture.Seen seen() {
        return seen;
    }

    public long firstSeen() {
        return firstSeen;
    }

    public long lastSeen() {
        return lastSeen;
    }

    /** {@link Picture.State#NEW} until sent; never {@code FORGOTTEN} outside the cache. */
    public Picture.State state() {
        return state;
    }

    /** Whether the website showed it and no longer does (removed or replaced there): the list leaves it out. */
    public boolean isRemovedOnSite() {
        return removedOnSite;
    }

    /** Whether it waits to be sent. */
    public boolean needsSending() {
        return state == Picture.State.NEW;
    }

    /** Sent (published or waiting for review) or on the website. */
    public boolean isSent() {
        return state == Picture.State.SENT || state == Picture.State.PENDING || state == Picture.State.ON_SITE;
    }

    /** The top-left frame places reported for it: sent with it, or with {@code POST /map-art/seen}. */
    public List<MapPlace> reportedPlaces() {
        return Collections.unmodifiableList(places);
    }

    /** Whether it was sent and its top-left frame here is far from every place reported for it. */
    public boolean isNewPlace(MapPlace place) {
        return isSent() && !place.isNearAny(places);
    }

    void reported(MapPlace place) {
        MapPlace.remember(places, place);
    }

    void setName(String name) {
        this.name = name;
    }

    void setSeen(Picture.Seen seen) {
        this.seen = seen;
    }

    void setLastSeen(long lastSeen) {
        this.lastSeen = lastSeen;
    }

    void setState(Picture.State state) {
        this.state = state;
    }

    void setRemovedOnSite(boolean removed) {
        this.removedOnSite = removed;
    }

    JsonObject toJson() {
        JsonObject json = layout.toJson();
        json.addProperty("name", name);
        json.add("seen", Picture.seenJson(seen));
        json.addProperty("first", firstSeen);
        json.addProperty("last", lastSeen);
        json.addProperty("state", state.name().toLowerCase(Locale.ROOT));
        if (source == Source.NAME) {
            json.addProperty("source", "name");
            if (namesDecide) {
                json.addProperty("decided", true);
            }
        }
        if (removedOnSite) {
            json.addProperty("removed", true);
        }
        if (!places.isEmpty()) {
            json.add("places", MapPlace.toJson(places));
        }
        return json;
    }

    /** A piece of the index file; {@code null} when it can't be read. */
    static @Nullable Piece fromJson(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            Picture.Seen seen = Picture.seenFromJson(json.getAsJsonObject("seen"));
            Piece piece = new Piece(
                    Layout.fromJson(json),
                    json.get("name").getAsString(),
                    seen,
                    json.get("first").getAsLong());
            piece.lastSeen = json.get("last").getAsLong();
            piece.state = Picture.state(json.get("state").getAsString());
            JsonElement source = json.get("source");
            piece.source = source != null && "name".equals(source.getAsString()) ? Source.NAME : Source.FRAME;
            JsonElement decided = json.get("decided");
            piece.namesDecide = piece.source == Source.NAME && decided != null && decided.getAsBoolean();
            JsonElement removed = json.get("removed");
            piece.removedOnSite = removed != null && removed.getAsBoolean();
            piece.places.addAll(MapPlace.listFromJson(json.get("places")));
            return piece;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
