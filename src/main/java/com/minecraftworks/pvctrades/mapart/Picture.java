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

    /** Where the picture itself stands, from found to on the website; a link is extra ({@link #needsLink()}). */
    public enum State {
        /** Not sent. */
        NEW,
        /** Sent and published. */
        SENT,
        /** Sent, waits for review: the account is not trusted yet. */
        PENDING,
        /** The website's gallery shows it. */
        ON_SITE,
        /** Removed by the player in an earlier version: kept so it isn't collected or sent again. */
        FORGOTTEN
    }

    /**
     * Where it was seen.
     *
     * @param kind in a frame, the inventory or a trade window
     */
    public record Seen(Kind kind, int x, int y, int z, String world) {
        public Seen {
            world = Position.worldId(world);
        }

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

    private final String hash;
    private final Set<Integer> mapIds = new LinkedHashSet<>();
    private String name = "";
    private Seen seen;
    private final long firstSeen;
    private long lastSeen;
    private @Nullable Link link;
    private State state = State.NEW;
    /** Collected from an unlocked (named) map: its map may still change, and then its picture is replaced. */
    private boolean unlocked;
    /** The link the last send carried; {@code null} when it went on its own or wasn't sent. */
    private @Nullable Link sentLink;
    /** Whether the website shows it with its linked item. */
    private boolean linkOnSite;
    /** When it was last sent (the client's clock), 0 when not known (sent by an earlier version). */
    private long sentAt;
    /** The frame places reported for it, oldest first. */
    private final List<MapPlace> places = new ArrayList<>();
    /**
     * Its JSON as last made, {@code null} after a change: saving a large cache made thousands of these each time. Never
     * changed once made (the index's text is written from it on the disk's thread).
     */
    private @Nullable JsonObject cachedJson;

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

    public State state() {
        return state;
    }

    /** Sent (published or waiting for review) or on the website. */
    public boolean isSent() {
        return state == State.SENT || state == State.PENDING || state == State.ON_SITE;
    }

    /** The link the last send carried, {@code null} for none. */
    public @Nullable Link sentLink() {
        return sentLink;
    }

    /** When it was last sent (the client's clock), 0 when not known. */
    public long sentAt() {
        return sentAt;
    }

    /** Whether the website shows it with its linked item. */
    public boolean isLinkOnSite() {
        return linkOnSite;
    }

    /** Sent without its link (on its own, or linked elsewhere then), and the website lacks the link: send again. */
    public boolean needsLink() {
        Link current = link;
        Link carried = sentLink;
        return current != null && isSent() && !linkOnSite && (carried == null || !carried.sameItem(current));
    }

    /** Whether there is something to send: the picture, or its link. */
    public boolean needsSending() {
        return state == State.NEW || needsLink();
    }

    /** The frame places reported for it: sent with it, or with {@code POST /map-art/seen}. */
    public List<MapPlace> reportedPlaces() {
        return Collections.unmodifiableList(places);
    }

    /** Whether it was sent and a frame here is far from every place reported for it: a place to report. */
    public boolean isNewPlace(MapPlace place) {
        return isSent() && !place.isNearAny(places);
    }

    void reported(MapPlace place) {
        MapPlace.remember(places, place);
        cachedJson = null;
    }

    /** Linked, sent or on the website: the cache keeps it whatever its age. */
    boolean isKept() {
        return link != null || isSent();
    }

    /** Whether it came from an unlocked map, whose picture may still change. */
    public boolean isUnlocked() {
        return unlocked;
    }

    void setUnlocked(boolean unlocked) {
        this.unlocked = unlocked;
        cachedJson = null;
    }

    void removeMapId(int id) {
        mapIds.remove(id);
        cachedJson = null;
    }

    void addMapId(int id) {
        mapIds.add(id);
        cachedJson = null;
    }

    void setName(String name) {
        this.name = name;
        cachedJson = null;
    }

    void setSeen(Seen seen) {
        this.seen = seen;
        cachedJson = null;
    }

    void setLastSeen(long lastSeen) {
        this.lastSeen = lastSeen;
        cachedJson = null;
    }

    /** Links it (or unlinks it); a link to another item (or slot) is not on the website until the index says so. */
    void setLink(@Nullable Link next) {
        Link previous = link;
        link = next;
        cachedJson = null;
        if (next == null || previous == null || !previous.sameItem(next)) {
            linkOnSite = false;
        }
    }

    /** It was sent, with this link or on its own. */
    void sent(@Nullable Link with, boolean published, long now) {
        sentLink = with;
        sentAt = now;
        cachedJson = null;
        if (state != State.ON_SITE) {
            state = published ? State.SENT : State.PENDING;
        }
    }

    /**
     * What the website's index says.
     *
     * @param inGallery whether its gallery has the picture
     * @param withLink whether its linked item lists the picture
     */
    boolean markOnSite(boolean inGallery, boolean withLink) {
        State next = state;
        if (inGallery || withLink) {
            next = State.ON_SITE;
        } else if (state == State.ON_SITE) {
            // Gone from the website (removed there): it stays sent, never sent again by itself
            next = State.SENT;
        }
        boolean changed = next != state || withLink != linkOnSite;
        state = next;
        linkOnSite = withLink;
        cachedJson = null;
        return changed;
    }

    /** Its JSON for the index: the same object until it changes, never to be changed by the caller. */
    JsonObject toJson() {
        JsonObject made = cachedJson;
        if (made == null) {
            made = makeJson();
            cachedJson = made;
        }
        return made;
    }

    private JsonObject makeJson() {
        JsonObject json = new JsonObject();
        json.addProperty("hash", hash);
        JsonArray ids = new JsonArray();
        mapIds.forEach(ids::add);
        json.add("maps", ids);
        json.addProperty("name", name);
        json.add("seen", seenJson(seen));
        json.addProperty("first", firstSeen);
        json.addProperty("last", lastSeen);
        Link current = link;
        if (current != null) {
            json.add("link", current.toJson());
        }

        json.addProperty("state", state.name().toLowerCase(Locale.ROOT));
        if (unlocked) {
            json.addProperty("unlocked", true);
        }
        Link carried = sentLink;
        if (carried != null) {
            json.add("sentLink", carried.toJson());
        }
        if (linkOnSite) {
            json.addProperty("linkOnSite", true);
        }
        if (sentAt != 0) {
            json.addProperty("sentAt", sentAt);
        }
        if (!places.isEmpty()) {
            json.add("places", MapPlace.toJson(places));
        }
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
            Seen seen = seenFromJson(json.getAsJsonObject("seen"));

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

            picture.state = state(json.get("state").getAsString());
            picture.unlocked = json.has("unlocked") && json.get("unlocked").getAsBoolean();
            picture.sentLink = Link.fromJson(json.get("sentLink"));
            picture.places.addAll(MapPlace.listFromJson(json.get("places")));
            picture.linkOnSite =
                    json.has("linkOnSite") && json.get("linkOnSite").getAsBoolean();
            picture.sentAt = json.has("sentAt") ? json.get("sentAt").getAsLong() : 0;
            return picture;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * A stored state. An earlier version's "linked" is a picture not sent; any other this version doesn't know (a later
     * version's) is sent, so it isn't sent again.
     */
    static State state(String stored) {
        for (State state : State.values()) {
            if (state.name().equalsIgnoreCase(stored)) {
                return state;
            }
        }
        return "linked".equalsIgnoreCase(stored) ? State.NEW : State.SENT;
    }

    static JsonObject seenJson(Seen seen) {
        JsonObject where = new JsonObject();
        where.addProperty("kind", seen.kind().name());
        where.addProperty("x", seen.x());
        where.addProperty("y", seen.y());
        where.addProperty("z", seen.z());
        where.addProperty("world", seen.world());
        return where;
    }

    static Seen seenFromJson(JsonObject where) {
        return new Seen(
                Kind.valueOf(where.get("kind").getAsString()),
                where.get("x").getAsInt(),
                where.get("y").getAsInt(),
                where.get("z").getAsInt(),
                where.get("world").getAsString());
    }
}
