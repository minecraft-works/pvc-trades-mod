package com.minecraftworks.pvctrades.mapart;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.deals.ShopDeals;

/**
 * The map art pictures of one server, in memory: the pictures, their links, the larger pictures ({@link
 * MapArtPieces}), the frames passed and the places to report. Opened from its files by {@link MapArtFiles#open}; a
 * change is saved {@link #SAVE_DELAY_MS} after it, through its {@link Disk}. Pictures not on disk yet are kept in
 * memory ({@link #unsaved}) until the disk wrote them. Used on one thread (the client thread).
 */
public final class MapArtCache {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Most pictures kept; past it the oldest that are neither linked nor sent go. */
    public static final int MAX_PICTURES = 20_000;
    /** A change is saved this long after it, with those that follow. */
    public static final long SAVE_DELAY_MS = 30_000;
    /**
     * What was sent shows on the website within this long: the index is edge-cached up to 15 minutes and read every 5.
     * A published piece not shown by then was removed there.
     */
    public static final long ON_SITE_WITHIN_MS = 20 * 60_000;
    /** A picture's last sighting is updated at most this often, so a wall in view doesn't change the index. */
    static final long LAST_SEEN_STEP_MS = 60_000;

    static final int VERSION = 1;

    /**
     * A map seen in the game.
     *
     * @param hash the picture's {@link MapColors#hash}
     * @param mapId the map id
     * @param name the item's custom name, empty for none
     * @param seen where
     */
    public record Sighting(String hash, int mapId, String name, Picture.Seen seen) {}

    /** Where the cache's files go ({@link MapArtFiles}): written in order, off the caller's thread. */
    public interface Disk {
        /**
         * Writes the pictures not on disk yet (by hash), then the index's JSON text, made on the writing thread (megabytes
         * for a large cache); {@code written} is told of each picture once its file is written (on that thread).
         */
        void save(Supplier<String> index, Map<String, byte[]> pictures, BiConsumer<String, byte[]> written);

        /** Deletes pictures' files. */
        void delete(List<String> hashes);
    }

    /** Frame places of sent pictures and pieces to report; not kept on disk: the frames are seen again. */
    private final PlaceQueue places = new PlaceQueue();

    private final CacheChanges changes = new CacheChanges();
    private final MapArtPieces pieces = new MapArtPieces(places, changes::changed);
    private final MapArtPictures pictures;
    /** The item frames with locked maps passed, for the walls. */
    private final FrameMemory frames = new FrameMemory();

    private final MapArtLinks links;

    /** An empty cache. */
    public MapArtCache(Disk disk) {
        this(disk, MAX_PICTURES);
    }

    MapArtCache(Disk disk, int maxPictures) {
        pictures = new MapArtPictures(maxPictures, places, pieces, disk, changes::changed, changes::sighted);
        links = new MapArtLinks(pictures, changes::changed);
    }

    /**
     * Keeps a picture the game showed.
     *
     * @param colors its 16,384 indices (copied when new)
     * @param now the clock, in milliseconds
     * @return whether the cache didn't have it
     */
    public boolean see(Sighting sighting, byte[] colors, long now) {
        return pictures.see(sighting, colors, links::offered, now);
    }

    /**
     * Whether a filled map's picture is collected: a locked map (map art); any map a trade window offers; every map
     * in an item frame or an item display (it only changes while someone holds it where it maps, so it is shown, not
     * used: an old shop's art, a wall of area maps); and a named one carried. Only an unlocked unnamed map in the
     * inventory is left out: an explorer's map in use, that keeps changing.
     *
     * @param hung in an item frame or an item display
     * @param name the item's custom name, empty for none
     */
    public static boolean collects(boolean locked, boolean offered, boolean hung, String name) {
        return locked || offered || hung || !name.isBlank();
    }

    /**
     * Keeps the picture of an unlocked map ({@link #collects}): known by its map id, as it may change. When the map id
     * shows another picture than before, that picture takes the old one's place: the old one goes (unless another map
     * still shows it) and the new one is new, to be sent.
     *
     * @return whether the cache didn't have it
     */
    public boolean seeUnlocked(Sighting sighting, byte[] colors, long now) {
        return pictures.seeUnlocked(sighting, colors, links::offered, now);
    }

    /**
     * A trade window of a listed shop offered a map, as itself or in a bundle: that is its link.
     *
     * @param link the listed shop's item
     */
    public void offer(int mapId, Link link, long now) {
        links.offer(mapId, link, now);
    }

    /**
     * Links the named pictures that have no better link to the filled map of that name a listed shop near
     * where they were seen sells ({@link MapArtLinker#byName}).
     *
     * @return the pictures it linked
     */
    public List<Picture> linkByName(List<ShopDeals.Shop> shops, long now) {
        return links.byName(shops, null, now);
    }

    /** {@link #linkByName(List, long)} for some pictures only, e.g. those that just came. */
    public List<Picture> linkByName(List<ShopDeals.Shop> shops, Collection<String> hashes, long now) {
        return links.byName(shops, hashes, now);
    }

    /**
     * The website took a picture.
     *
     * @param link the link the request carried, {@code null} when it went on its own
     * @param published true when published (204), false when it waits for review (202)
     */
    public void sent(String hash, @Nullable Link link, boolean published, long now) {
        sent(hash, link, null, published, now);
    }

    /**
     * The website took a picture, with where it was seen: a frame's place is reported with it.
     *
     * @param seen the request's {@code seen}
     */
    public void sent(String hash, @Nullable Link link, Picture.@Nullable Seen seen, boolean published, long now) {
        pictures.sent(hash, link, seen, published, now);
    }

    /**
     * Marks the pictures the website's gallery (or their linked item) shows as on the website, and whether it has
     * each one's link. One it no longer shows was removed there: it stays sent, so it isn't sent again by itself.
     */
    public void markOnSite(MapArtIndex index, long now) {
        markOnSite(index, now, now);
    }

    /**
     * Marks the pictures and larger pictures the website shows as on the website ({@link #markOnSite(MapArtIndex,
     * long)}), and settles the published larger pictures it doesn't show: covered when one of its pieces holds any of
     * their maps under another key (laid out by hand there, which wins), removed when none does and they were sent at
     * least {@link #ON_SITE_WITHIN_MS} before the index was read. Both are final until the website shows their own key.
     *
     * @param readAt when the index was last read (a 304 counts): what was sent before it shows unless removed
     */
    public void markOnSite(MapArtIndex index, long readAt, long now) {
        pictures.markOnSite(index, now);
        pieces.markOnSite(index, readAt, now);
    }

    /**
     * Keeps a larger picture found on a wall; the same wall seen again is the same piece. A smaller part of it
     * found before (its frames came in one by one) and not sent goes.
     *
     * @return whether the cache didn't have it
     */
    public boolean seePiece(PieceDetector.Found found, String world, long now) {
        return pieces.see(found, world, now);
    }

    /**
     * Keeps a larger picture its maps' names make ({@link NamePieces}), unless one with these maps is known already
     * (found on a wall, or forgotten), or a bigger one holds them. Names that fill their whole grid win over a wall of
     * the same maps laid out otherwise. Its place is where its top-left map was seen.
     *
     * @return whether the cache didn't have it
     */
    public boolean seeNamePiece(NamePieces.Found found, long now) {
        Picture topLeft = picture(found.topLeft());
        return topLeft != null && pieces.seeNamePiece(found, topLeft.seen(), now);
    }

    /**
     * Whether a bigger larger picture that isn't forgotten holds all of this one's maps, or another holds the same
     * maps and wins (a wall over names that leave places open, names that fill their grid over a wall): then this one
     * is a part of it, or wrong, and never sent.
     */
    public boolean isSubPiece(Piece piece) {
        return pieces.isSubPiece(piece);
    }

    /**
     * Drops the larger pictures that are parts of others ({@link #isSubPiece}): a wall's column found before the
     * whole wall, even when it was sent.
     *
     * @return how many went
     */
    public int dropSubPieces(long now) {
        return pieces.dropSubPieces(now);
    }

    /**
     * Drops the larger pictures not sent yet that no longer hold together (found by an earlier version, say); sent
     * and forgotten ones stay.
     *
     * @return how many went
     */
    public int dropPieces(Predicate<Piece> fallsApart, long now) {
        return pieces.drop(fallsApart, now);
    }

    /** A larger picture that isn't forgotten, or {@code null}. */
    public @Nullable Piece piece(String key) {
        return pieces.piece(key);
    }

    /** The larger pictures, newest first; forgotten ones left out. */
    public List<Piece> pieces() {
        return pieces.list();
    }

    /** The pictures that are maps of a larger picture (not forgotten): the galleries show the piece instead. */
    public Set<String> pieceHashes() {
        return pieces.hashes();
    }

    /**
     * The website took a larger picture.
     *
     * @param seen the request's {@code seen}, the top-left frame: reported with it
     * @param published true when published (204), false when it waits for review (202)
     */
    public void pieceSent(String key, Picture.Seen seen, boolean published, long now) {
        pieces.sent(key, seen, published, now);
    }

    /** Remembers a frame seen holding a locked map. */
    public void rememberFrame(FrameMemory.Frame frame, long now) {
        if (frames.see(frame)) {
            changes.unsaved(now);
        }
    }

    /** Forgets a frame seen empty, holding something else, or gone. */
    public void forgetFrame(String world, int x, int y, int z, String facing, long now) {
        if (frames.forget(world, x, y, z, facing)) {
            changes.unsaved(now);
        }
    }

    /** The item frames with locked maps remembered. */
    public FrameMemory frames() {
        return frames;
    }

    /** The places of the next {@code POST /map-art/seen}, at most {@link PlaceQueue#MAX_PER_REQUEST}; empty for none. */
    public List<PlaceQueue.Entry> placesDue() {
        return places.next();
    }

    /** How many places wait to be reported. */
    public int placesWaiting() {
        return places.size();
    }

    /** The website took these places: they are reported for their pictures and pieces. */
    public void placesReported(List<PlaceQueue.Entry> done, long now) {
        places.remove(done);
        for (PlaceQueue.Entry entry : done) {
            if (entry.piece()) {
                pieces.reported(entry.id(), entry.place());
            } else {
                pictures.reported(entry.id(), entry.place());
            }
        }
        changes.changed(now);
    }

    /** The website refused these places for good: they go without being reported. */
    public void placesDropped(List<PlaceQueue.Entry> refused) {
        places.remove(refused);
    }

    /** A picture that isn't forgotten, or {@code null}. */
    public @Nullable Picture picture(String hash) {
        return pictures.picture(hash);
    }

    /** The picture of a map id, when the cache has it and it isn't forgotten. */
    public @Nullable Picture byMapId(int mapId) {
        return pictures.byMapId(mapId);
    }

    /** Whether a picture was forgotten: it isn't collected again. */
    public boolean isForgotten(String hash) {
        return pictures.isForgotten(hash);
    }

    /** The pictures named anew (seen with another name) since the last call: their names may make pieces. */
    public List<String> takeRenamed() {
        return pictures.takeRenamed();
    }

    /** The pictures, newest first; forgotten ones left out. */
    public List<Picture> pictures() {
        return pictures.list();
    }

    /** The listed shop's item a trade window offered a map id as, or {@code null}. */
    public @Nullable Link offered(int mapId) {
        return links.offered(mapId);
    }

    /**
     * A picture's indices while its file isn't written yet, else {@code null} (read it with {@link MapArtColors}).
     * Safe on any thread: the disk's thread removes them once written.
     */
    public byte @Nullable [] unsaved(String hash) {
        return pictures.unsaved(hash);
    }

    /** Saves when a change is {@link #SAVE_DELAY_MS} old. */
    public void saveIfDue(long now) {
        if (changes.isSaveDue(now, SAVE_DELAY_MS)) {
            save();
        }
    }

    /** Writes the index and the new pictures' files (through the disk, off this thread). */
    public void save() {
        if (!changes.takeUnsaved()) {
            return;
        }
        // The tree here (never changed after: new, or pictures' and frames' kept JSON), its text on the disk's thread
        pictures.save(toJson()::toString);
    }

    private JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("v", VERSION);
        json.add("pictures", pictures.toJson());
        json.add("offered", links.toJson());
        json.add("pieces", pieces.toJson());
        json.add("frames", frames.toJson());
        return json;
    }

    /**
     * Fills an empty cache from its saved index; one of another version, or that can't be read, starts afresh (as far
     * as it was read). Any thread, before the cache is handed to its own.
     */
    void load(JsonObject json) {
        try {
            if (json.get("v").getAsInt() != VERSION) {
                LOG.warn("Map art index is of another version: starting afresh");
                return;
            }
            pictures.load(json.getAsJsonArray("pictures"));
            links.load(json.getAsJsonArray("offered"));
            frames.load(json.get("frames"));
            pieces.load(json.getAsJsonArray("pieces"));
        } catch (RuntimeException e) {
            LOG.warn("Could not read the map art index: starting afresh", e);
        }
    }

    /** Counts the changes of pictures, links and larger pictures (not frames'): a different number means a change. */
    public long revision() {
        return changes.revision();
    }

    /** {@link #revision} but sightings' changes (they come every look): for what is sent and settled. */
    public long sendRevision() {
        return changes.sendRevision();
    }
}
