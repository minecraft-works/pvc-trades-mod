package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/** A picture in the cache: what the mod knows of one map art picture. Changed only through {@link MapArtCache}. */
public final class Picture {
    /** Where a picture was seen. */
    public enum Kind {
        /** In an item frame: the frame's block. */
        FRAME,
        /** In the player's inventory: the player's block. */
        INVENTORY,
        /** Offered in a trade window: the player's block. */
        TRADE
    }

    /** Where it stands in the mod's work, from found to on the website. */
    public enum State {
        /** Not linked to a shop's item. */
        NEW,
        /** Linked, not sent. */
        LINKED,
        /** Sent and published. */
        SENT,
        /** Sent, waits for review: the account is not trusted yet. */
        PENDING,
        /** The website shows it for its linked item. */
        ON_SITE,
        /** The player removed it: kept only so it isn't collected again. */
        FORGOTTEN
    }

    /**
     * Where it was seen.
     *
     * @param kind in a frame, the inventory or a trade window
     */
    public record Seen(Kind kind, int x, int y, int z, String world) {
        public Position place() {
            return new Position(x, y, z, world);
        }

        /** e.g. "item frame at -56 66 57", "in your inventory at 3 64 -2 in the Nether" */
        public String describe() {
            String where = switch (kind) {
                case FRAME -> "item frame at ";
                case INVENTORY -> "in your inventory at ";
                case TRADE -> "in a trade window at ";
            };
            String in = switch (world) {
                case Position.NETHER -> " in the Nether";
                case Position.END -> " in the End";
                default -> "";
            };
            return where + x + " " + y + " " + z + in;
        }
    }

    /**
     * The bundle a trade window offered it in.
     *
     * @param type the bundle's type as the feed writes it: {@code BUNDLE}, {@code RED_BUNDLE}…
     * @param slot its place among the bundle's maps, 0 first
     * @param size how many maps the bundle holds
     */
    public record Bundle(String type, String name, int slot, int size) {}

    private final String hash;
    private final Set<Integer> mapIds = new LinkedHashSet<>();
    private String name = "";
    private Seen seen;
    private final long firstSeen;
    private long lastSeen;
    private @Nullable Link link;
    private @Nullable Bundle bundle;
    private State state = State.NEW;

    Picture(String hash, Seen seen, long firstSeen) {
        this.hash = hash;
        this.seen = seen;
        this.firstSeen = firstSeen;
        this.lastSeen = firstSeen;
    }

    public String hash() {
        return hash;
    }

    /** Its map ids: copies of a map share one, but a picture may be made more than once. */
    public Set<Integer> mapIds() {
        return Collections.unmodifiableSet(mapIds);
    }

    /** The first map id it was seen with: the one sent. */
    public int mapId() {
        return mapIds.iterator().next();
    }

    /** The item's custom name, empty for none. */
    public String name() {
        return name;
    }

    public Seen seen() {
        return seen;
    }

    public long firstSeen() {
        return firstSeen;
    }

    public long lastSeen() {
        return lastSeen;
    }

    public @Nullable Link link() {
        return link;
    }

    public @Nullable Bundle bundle() {
        return bundle;
    }

    public State state() {
        return state;
    }

    /** Linked to a shop's item, and not forgotten. */
    public boolean isLinked() {
        return link != null && state != State.FORGOTTEN;
    }

    /** Linked, sent or on the website: the cache keeps it whatever its age. */
    boolean isKept() {
        return link != null || state == State.SENT || state == State.PENDING || state == State.ON_SITE;
    }

    void addMapId(int id) {
        mapIds.add(id);
    }

    void setName(String name) {
        this.name = name;
    }

    void setSeen(Seen seen) {
        this.seen = seen;
    }

    void setLastSeen(long lastSeen) {
        this.lastSeen = lastSeen;
    }

    void setBundle(@Nullable Bundle bundle) {
        this.bundle = bundle;
    }

    void setState(State state) {
        this.state = state;
    }

    /** Links it; a link to another item (or slot) makes a sent picture one to send again. */
    void setLink(@Nullable Link next) {
        Link previous = link;
        link = next;
        if (state == State.FORGOTTEN) {
            return;
        }
        if (next == null) {
            state = State.NEW;
        } else if (state == State.NEW || previous == null || !previous.sameItem(next)) {
            state = State.LINKED;
        }
    }

    /** Forgets it: no link, and not collected again. */
    void forget() {
        link = null;
        bundle = null;
        state = State.FORGOTTEN;
    }

    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("hash", hash);
        JsonArray ids = new JsonArray();
        mapIds.forEach(ids::add);
        json.add("maps", ids);
        json.addProperty("name", name);
        JsonObject where = new JsonObject();
        where.addProperty("kind", seen.kind().name());
        where.addProperty("x", seen.x());
        where.addProperty("y", seen.y());
        where.addProperty("z", seen.z());
        where.addProperty("world", seen.world());
        json.add("seen", where);
        json.addProperty("first", firstSeen);
        json.addProperty("last", lastSeen);
        Link current = link;
        if (current != null) {
            json.add("link", current.toJson());
        }
        Bundle held = bundle;
        if (held != null) {
            JsonObject in = new JsonObject();
            in.addProperty("type", held.type());
            in.addProperty("name", held.name());
            in.addProperty("slot", held.slot());
            in.addProperty("size", held.size());
            json.add("bundle", in);
        }
        json.addProperty("state", state.name().toLowerCase(Locale.ROOT));
        return json;
    }

    /** A picture of the index file; {@code null} when it can't be read. */
    static @Nullable Picture fromJson(JsonElement element) {
        try {
            JsonObject json = element.getAsJsonObject();
            String hash = json.get("hash").getAsString();
            if (!hash.matches("[0-9a-f]{64}")) {
                return null;
            }
            JsonObject where = json.getAsJsonObject("seen");
            Seen seen = new Seen(
                    Kind.valueOf(where.get("kind").getAsString()),
                    where.get("x").getAsInt(),
                    where.get("y").getAsInt(),
                    where.get("z").getAsInt(),
                    where.get("world").getAsString());
            Picture picture = new Picture(hash, seen, json.get("first").getAsLong());
            picture.lastSeen = json.get("last").getAsLong();
            List<Integer> ids = new ArrayList<>();
            for (JsonElement id : json.getAsJsonArray("maps")) {
                ids.add(id.getAsInt());
            }
            if (ids.isEmpty()) {
                return null;
            }
            picture.mapIds.addAll(ids);
            picture.name = json.has("name") ? json.get("name").getAsString() : "";
            picture.link = Link.fromJson(json.get("link"));
            JsonElement in = json.get("bundle");
            if (in != null && in.isJsonObject()) {
                JsonObject held = in.getAsJsonObject();
                picture.bundle = new Bundle(
                        held.get("type").getAsString(),
                        held.get("name").getAsString(),
                        held.get("slot").getAsInt(),
                        held.get("size").getAsInt());
            }
            picture.state = State.valueOf(json.get("state").getAsString().toUpperCase(Locale.ROOT));
            return picture;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
