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
        // Not a compact constructor: NullAway then reads the parameter's type argument as non-null
        public Layout(int width, int height, List<@Nullable Cell> cells) {
            if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE || cells.size() != width * height) {
                throw new IllegalArgumentException("Not a piece of " + width + " × " + height);
            }
            this.width = width;
            this.height = height;
            this.cells = Collections.unmodifiableList(new ArrayList<>(cells));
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
            int maps = 0;
            for (Cell cell : cells) {
                if (cell != null) {
                    maps++;
                }
            }
            return maps;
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
    /** The layout never changes: its pictures and map count are worked out once (they are asked in loops). */
    private final Set<String> hashes;

    private final int maps;
    private String name;
    private Picture.Seen seen;
    private final long firstSeen;
    private long lastSeen;
    private Picture.State state = Picture.State.NEW;
    /** Removed on the website: sent long enough ago and not in its index, nor any of its maps in another piece. */
    private boolean removedOnSite;
    /** The website's piece that holds its maps under another key (laid out by hand there, which wins). */
    private @Nullable String coveredBy;
    /** When it was last sent, 0 when not known (sent by an earlier version). */
    private long sentAt;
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
        this.hashes = Collections.unmodifiableSet(layout.hashes());
        this.maps = layout.maps();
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

    /** {@link Layout#hashes()} of its layout, kept: the same unmodifiable set every time. */
    public Set<String> hashes() {
        return hashes;
    }

    /** {@link Layout#maps()} of its layout, kept. */
    public int maps() {
        return maps;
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

    /** Whether it was removed on the website: final, never sent again by itself. */
    public boolean isRemovedOnSite() {
        return removedOnSite;
    }

    /**
     * The name (or size) of the website's piece that holds its maps under another key, {@code null} when none does:
     * final, never sent again by itself, as a layout made by hand there wins.
     */
    public @Nullable String coveredBy() {
        return coveredBy;
    }

    /** Covered by or removed on the website: it stays as it is until the website shows its own key. */
    public boolean isSettledOnSite() {
        return removedOnSite || coveredBy != null;
    }

    /** When it was last sent (the client's clock), 0 when not known. */
    public long sentAt() {
        return sentAt;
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

    void setCoveredBy(@Nullable String name) {
        this.coveredBy = name;
    }

    void setSentAt(long at) {
        this.sentAt = at;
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
        // The state stays "sent": earlier versions read only these fields they know, and send nothing again
        if (removedOnSite) {
            json.addProperty("removed", true);
        }
        String cover = coveredBy;
        if (cover != null) {
            json.addProperty("coveredBy", cover);
        }
        if (sentAt != 0) {
            json.addProperty("sentAt", sentAt);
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
            JsonElement cover = json.get("coveredBy");
            piece.coveredBy = cover == null || cover.isJsonNull() ? null : cover.getAsString();
            JsonElement sent = json.get("sentAt");
            piece.sentAt = sent == null ? 0 : sent.getAsLong();
            piece.places.addAll(MapPlace.listFromJson(json.get("places")));
            return piece;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
