package com.minecraftworks.pvctrades.mapart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Predicate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.deals.ShopDeals;

/**
 * The map art pictures of one server, on disk ({@code config/pvctrades/map-art/<server>/}): {@code index.json} and
 * {@code pictures/<hash>.bin}, the indices as raw deflate. Read when first used; saved {@link #SAVE_DELAY_MS} after a
 * change, the files written on the {@code io} executor. Used on one thread (the client thread).
 */
public final class MapArtCache {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Most pictures kept; past it the oldest that are neither linked nor sent go. */
    public static final int MAX_PICTURES = 20_000;
    /** Most larger pictures kept; past it the oldest not sent go. */
    static final int MAX_PIECES = 1_000;
    /** Most map ids remembered from trade windows. */
    static final int MAX_OFFERED = 20_000;
    /** A change is saved this long after it, with those that follow. */
    public static final long SAVE_DELAY_MS = 30_000;
    /**
     * What was sent shows on the website within this long: the index is edge-cached up to 15 minutes and read every 5.
     * A published piece not shown by then was removed there.
     */
    public static final long ON_SITE_WITHIN_MS = 20 * 60_000;
    /** A picture's last sighting is updated at most this often, so a wall in view doesn't change the index. */
    static final long LAST_SEEN_STEP_MS = 60_000;

    private static final int VERSION = 1;
    private static final String INDEX = "index.json";
    private static final String PICTURES = "pictures";

    /**
     * A map seen in the game.
     *
     * @param hash the picture's {@link MapColors#hash}
     * @param mapId the map id
     * @param name the item's custom name, empty for none
     * @param seen where
     */
    public record Sighting(String hash, int mapId, String name, Picture.Seen seen) {}

    private final Path folder;
    private final Executor io;
    private final int maxPictures;
    private final Map<String, Picture> pictures = new LinkedHashMap<>();
    private final Map<String, Piece> pieces = new LinkedHashMap<>();
    /** The item frames with locked maps passed, for the walls. */
    private final FrameMemory frames = new FrameMemory();
    /** Frame places of sent pictures and pieces to report; not kept on disk: the frames are seen again. */
    private final PlaceQueue places = new PlaceQueue();

    private final Map<Integer, String> byMapId = new HashMap<>();
    /** Map id → the listed shop's item a trade window offered it as. */
    private final Map<Integer, Link> offered = new LinkedHashMap<>();
    /** Pictures not on disk yet; the io executor removes them once written. */
    private final Map<String, byte[]> unsaved = new ConcurrentHashMap<>();

    private long revision;
    private boolean loaded;
    private boolean dirty;
    private long changedAt;

    /**
     * @param folder this server's folder
     * @param io runs the file writes, in order
     */
    public MapArtCache(Path folder, Executor io) {
        this(folder, io, MAX_PICTURES);
    }

    MapArtCache(Path folder, Executor io, int maxPictures) {
        this.folder = folder;
        this.io = io;
        this.maxPictures = maxPictures;
    }

    /** A server's folder name: its address in lowercase, other characters than letters, digits, dot and dash as "_". */
    public static String folderName(String server) {
        String name = server.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.-]", "_");
        name = name.replaceAll("^\\.+", "");
        return name.isEmpty() ? "server" : name;
    }

    /**
     * Keeps a picture the game showed.
     *
     * @param colors its 16,384 indices (copied when new)
     * @param now the clock, in milliseconds
     * @return whether the cache didn't have it
     */
    public boolean see(Sighting sighting, byte[] colors, long now) {
        load();
        String hash = sighting.hash();
        Picture picture = pictures.get(hash);
        boolean added = picture == null;
        if (picture == null) {
            picture = new Picture(hash, sighting.seen(), now);
            pictures.put(hash, picture);
            unsaved.put(hash, colors.clone());
            changed(now);
        }
        if (picture.state() == Picture.State.FORGOTTEN) {
            return false;
        }
        if (!picture.mapIds().contains(sighting.mapId())) {
            picture.addMapId(sighting.mapId());
            changed(now);
        }
        byMapId.put(sighting.mapId(), hash);
        if (!sighting.name().isEmpty() && !sighting.name().equals(picture.name())) {
            picture.setName(sighting.name());
            changed(now);
        }
        Picture.Kind kind = picture.seen().kind();
        boolean moves = sighting.seen().kind() == Picture.Kind.FRAME
                || (sighting.seen().kind() == Picture.Kind.TRADE && kind != Picture.Kind.FRAME);
        if (!added && moves && !sighting.seen().equals(picture.seen())) {
            picture.setSeen(sighting.seen());
            changed(now);
        }
        if (now - picture.lastSeen() >= LAST_SEEN_STEP_MS) {
            picture.setLastSeen(now);
            changed(now);
        }
        Link exact = offered.get(sighting.mapId());
        if (exact != null && !exact.equals(picture.link())) {
            link(picture, exact, now);
        }
        queuePlace(false, hash, picture, sighting.seen());
        if (added) {
            prune();
        }
        return added;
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
        load();
        String old = byMapId.get(sighting.mapId());
        Picture previous = old == null || old.equals(sighting.hash()) ? null : pictures.get(old);
        if (previous != null && previous.isUnlocked()) {
            replace(previous, sighting.mapId(), now);
        }
        boolean added = see(sighting, colors, now);
        Picture picture = pictures.get(sighting.hash());
        if (added && picture != null) {
            picture.setUnlocked(true);
        }
        return added;
    }

    /** An unlocked map no longer shows this picture: it goes when no other map shows it. */
    private void replace(Picture previous, int mapId, long now) {
        String hash = previous.hash();
        previous.removeMapId(mapId);
        byMapId.remove(mapId, hash);
        if (previous.mapIds().isEmpty()) {
            // Every frame that showed it holds one of its map ids: none is left
            pictures.remove(hash);
            unsaved.remove(hash);
            pieces.values()
                    .removeIf(piece -> piece.state() == Picture.State.NEW
                            && piece.layout().hashes().contains(hash));
            Path gone = file(hash);
            io.execute(() -> delete(gone));
        }
        changed(now);
    }

    /** Queues a frame's place of a sent picture or piece that is far from those reported for it. */
    private void queuePlace(boolean piece, String id, Picture picture, Picture.Seen seen) {
        MapPlace place = MapPlace.of(seen);
        if (place != null && picture.isNewPlace(place)) {
            places.add(new PlaceQueue.Entry(piece, id, place));
        }
    }

    /**
     * A trade window of a listed shop offered a map, as itself or in a bundle: that is its link.
     *
     * @param link the listed shop's item
     */
    public void offer(int mapId, Link link, long now) {
        load();
        if (!link.equals(offered.get(mapId))) {
            offered.remove(mapId);
            offered.put(mapId, link);
            while (offered.size() > MAX_OFFERED) {
                offered.remove(offered.keySet().iterator().next());
            }
            changed(now);
        }
        Picture picture = byMapId(mapId);
        if (picture != null && !link.equals(picture.link())) {
            link(picture, link, now);
        }
    }

    /**
     * Links the named pictures that have no better link to the filled map of that name a listed shop near
     * where they were seen sells ({@link MapArtLinker#byName}).
     *
     * @return the pictures it linked
     */
    public List<Picture> linkByName(List<ShopDeals.Shop> shops, long now) {
        load();
        return linkPicturesByName(shops, pictures.values(), now);
    }

    /** {@link #linkByName(List, long)} for some pictures only, e.g. those that just came. */
    public List<Picture> linkByName(List<ShopDeals.Shop> shops, Collection<String> hashes, long now) {
        List<Picture> some = new ArrayList<>();
        for (String hash : hashes) {
            Picture picture = picture(hash);
            if (picture != null) {
                some.add(picture);
            }
        }
        return linkPicturesByName(shops, some, now);
    }

    private List<Picture> linkPicturesByName(List<ShopDeals.Shop> shops, Collection<Picture> candidates, long now) {
        List<Picture> linked = new ArrayList<>();
        if (shops.isEmpty()) {
            return linked;
        }
        for (Picture picture : candidates) {
            Link current = picture.link();
            if (picture.state() == Picture.State.FORGOTTEN
                    || (current != null && current.source() != Link.Source.NAME)) {
                continue;
            }
            Link link = MapArtLinker.byName(shops, picture.seen().place(), picture.name());
            if (link != null && !link.equals(current)) {
                link(picture, link, now);
                linked.add(picture);
            }
        }
        return linked;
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
        Picture picture = picture(hash);
        if (picture == null) {
            return;
        }
        picture.sent(link, published, now);
        MapPlace place = seen == null ? null : MapPlace.of(seen);
        if (place != null) {
            picture.reported(place);
        }
        changed(now);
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
        load();
        for (Picture picture : pictures.values()) {
            if (picture.state() == Picture.State.FORGOTTEN) {
                continue;
            }
            Link link = picture.link();
            boolean withLink = link != null && index.lists(link, picture.hash());
            if (picture.markOnSite(index.inGallery(picture.hash()), withLink)) {
                changed(now);
            }
        }
        for (Piece piece : pieces.values()) {
            if (piece.state() == Picture.State.FORGOTTEN) {
                continue;
            }
            if (index.hasPiece(piece.key())) {
                if (piece.state() != Picture.State.ON_SITE || piece.isSettledOnSite()) {
                    piece.setState(Picture.State.ON_SITE);
                    piece.setRemovedOnSite(false);
                    piece.setCoveredBy(null);
                    changed(now);
                }
                continue;
            }
            boolean wasShown = piece.state() == Picture.State.ON_SITE;
            if (wasShown) {
                // Gone from the website: never sent again by itself
                piece.setState(Picture.State.SENT);
                changed(now);
            }
            if (piece.state() == Picture.State.SENT && !piece.isSettledOnSite() && readAt > piece.sentAt()) {
                settle(piece, index, readAt, wasShown, now);
            }
        }
    }

    /** A published piece the index doesn't show: covered by another, or removed once it had time to show. */
    private void settle(Piece piece, MapArtIndex index, long readAt, boolean wasShown, long now) {
        MapArtIndex.SitePiece cover = index.covering(piece.layout().hashes());
        if (cover != null) {
            String name = cover.name().strip();
            piece.setCoveredBy(
                    name.isEmpty()
                            ? cover.layout().width() + "×" + cover.layout().height()
                            : name);
            changed(now);
        } else if (wasShown || readAt - piece.sentAt() >= ON_SITE_WITHIN_MS) {
            piece.setRemovedOnSite(true);
            changed(now);
        }
    }

    /**
     * Keeps a larger picture found on a wall; the same wall seen again is the same piece. A smaller part of it
     * found before (its frames came in one by one) and not sent goes.
     *
     * @return whether the cache didn't have it
     */
    public boolean seePiece(PieceDetector.Found found, String world, long now) {
        load();
        Piece.Layout layout = found.layout();
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, found.x(), found.y(), found.z(), world);
        Piece piece = pieces.get(layout.key());
        if (piece != null) {
            if (piece.state() == Picture.State.FORGOTTEN) {
                return false;
            }
            if (!found.name().isEmpty() && !found.name().equals(piece.name())) {
                piece.setName(found.name());
                changed(now);
            }
            if (!seen.equals(piece.seen())) {
                piece.setSeen(seen);
                changed(now);
            }
            if (now - piece.lastSeen() >= LAST_SEEN_STEP_MS) {
                piece.setLastSeen(now);
                changed(now);
            }
            MapPlace place = MapPlace.of(seen);
            if (place != null && piece.isNewPlace(place)) {
                places.add(new PlaceQueue.Entry(true, piece.key(), place));
            }
            return false;
        }
        return keep(new Piece(layout, found.name(), seen, now), now);
    }

    /**
     * Keeps a new larger picture unless a bigger one holds all its maps, and drops the smaller ones not sent whose
     * maps it holds (a wall's columns found before the whole wall).
     *
     * @return whether it was kept
     */
    private boolean keep(Piece piece, long now) {
        pieces.put(piece.key(), piece);
        changed(now);
        dropSubPieces(now);
        if (pieces.size() > MAX_PIECES) {
            pieces.values().stream()
                    .filter(old -> old.state() == Picture.State.NEW)
                    .min(Comparator.comparingLong(Piece::lastSeen))
                    .ifPresent(old -> pieces.remove(old.key()));
        }
        return pieces.containsKey(piece.key());
    }

    /**
     * Keeps a larger picture its maps' names make ({@link NamePieces}), unless one with these maps is known already
     * (found on a wall, or forgotten), or a bigger one holds them. Names that fill their whole grid win over a wall of
     * the same maps laid out otherwise. Its place is where its top-left map was seen.
     *
     * @return whether the cache didn't have it
     */
    public boolean seeNamePiece(NamePieces.Found found, long now) {
        load();
        Picture topLeft = picture(found.topLeft());
        if (topLeft == null || pieces.containsKey(found.layout().key())) {
            return false;
        }
        Set<String> hashes = found.layout().hashes();
        for (Piece known : pieces.values()) {
            boolean beaten = found.decisive()
                    && known.source() == Piece.Source.FRAME
                    && known.state() != Picture.State.FORGOTTEN
                    && !sameArrangement(known.layout(), found.layout());
            if (known.layout().hashes().equals(hashes) && !beaten) {
                return false;
            }
        }
        Piece piece = new Piece(found.layout(), found.name(), topLeft.seen(), now, Piece.Source.NAME);
        piece.setNamesDecide(found.decisive());
        return keep(piece, now);
    }

    /**
     * Whether a bigger larger picture that isn't forgotten holds all of this one's maps, or another holds the same
     * maps and wins (a wall over names that leave places open, names that fill their grid over a wall): then this one
     * is a part of it, or wrong, and never sent.
     */
    public boolean isSubPiece(Piece piece) {
        load();
        Set<String> hashes = piece.layout().hashes();
        for (Piece other : pieces.values()) {
            if (other == piece || other.state() == Picture.State.FORGOTTEN) {
                continue;
            }
            int maps = piece.layout().maps();
            int otherMaps = other.layout().maps();
            if (other.layout().hashes().containsAll(hashes)
                    && overlaps(piece, other)
                    && (otherMaps > maps || (otherMaps == maps && beats(other, piece)))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Of two larger pictures of the same maps, whether the first wins: names that say every place win over a wall
     * that places them otherwise; else the wall (which also knows how each map is turned).
     */
    private static boolean beats(Piece winner, Piece loser) {
        if (winner.source() == loser.source()) {
            return false;
        }
        Piece named = winner.source() == Piece.Source.NAME ? winner : loser;
        boolean namesWin = named.namesDecide() && !sameArrangement(winner.layout(), loser.layout());
        return namesWin == (winner == named);
    }

    /** Whether two layouts put the same maps in the same places, however each is turned. */
    private static boolean sameArrangement(Piece.Layout first, Piece.Layout second) {
        if (first.width() != second.width() || first.height() != second.height()) {
            return false;
        }
        for (int i = 0; i < first.cells().size(); i++) {
            Piece.Cell a = first.cells().get(i);
            Piece.Cell b = second.cells().get(i);
            if (a == null ? b != null : b == null || !a.hash().equals(b.hash())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether two larger pictures can be one: walls in one world close together (the same maps may hang as another
     * picture elsewhere); a picture by names is where its maps are.
     */
    private static boolean overlaps(Piece piece, Piece other) {
        if (piece.source() == Piece.Source.NAME || other.source() == Piece.Source.NAME) {
            return true;
        }
        return piece.seen().world().equals(other.seen().world())
                && piece.seen().place().distanceTo(other.seen().place()) <= 2 * Piece.MAX_SIDE;
    }

    /**
     * Drops the larger pictures that are parts of others ({@link #isSubPiece}): a wall's column found before the
     * whole wall, even when it was sent.
     *
     * @return how many went
     */
    public int dropSubPieces(long now) {
        load();
        List<Piece> parts = pieces.values().stream()
                .filter(piece -> piece.state() != Picture.State.FORGOTTEN && isSubPiece(piece))
                .toList();
        parts.forEach(part -> pieces.remove(part.key()));
        if (!parts.isEmpty()) {
            changed(now);
        }
        return parts.size();
    }

    /** A larger picture that isn't forgotten, or {@code null}. */
    public @Nullable Piece piece(String key) {
        load();
        Piece piece = pieces.get(key);
        return piece == null || piece.state() == Picture.State.FORGOTTEN ? null : piece;
    }

    /** The larger pictures, newest first; forgotten ones left out. */
    public List<Piece> pieces() {
        load();
        return pieces.values().stream()
                .filter(piece -> piece.state() != Picture.State.FORGOTTEN)
                .sorted(Comparator.comparingLong(Piece::firstSeen).reversed())
                .toList();
    }

    /** The pictures that are maps of a larger picture (not forgotten): the galleries show the piece instead. */
    public Set<String> pieceHashes() {
        load();
        Set<String> hashes = new HashSet<>();
        for (Piece piece : pieces.values()) {
            if (piece.state() != Picture.State.FORGOTTEN) {
                hashes.addAll(piece.layout().hashes());
            }
        }
        return hashes;
    }

    /** Remembers a frame seen holding a locked map. */
    public void rememberFrame(FrameMemory.Frame frame, long now) {
        load();
        if (frames.see(frame)) {
            changed(now);
        }
    }

    /** Forgets a frame seen empty, holding something else, or gone. */
    public void forgetFrame(String world, int x, int y, int z, String facing, long now) {
        load();
        if (frames.forget(world, x, y, z, facing)) {
            changed(now);
        }
    }

    /** The item frames with locked maps remembered. */
    public FrameMemory frames() {
        load();
        return frames;
    }

    /**
     * Drops the larger pictures not sent yet that no longer hold together (found by an earlier version, say); sent
     * and forgotten ones stay.
     *
     * @return how many went
     */
    public int dropPieces(Predicate<Piece> fallsApart, long now) {
        load();
        int before = pieces.size();
        pieces.values().removeIf(piece -> piece.state() == Picture.State.NEW && fallsApart.test(piece));
        int dropped = before - pieces.size();
        if (dropped > 0) {
            changed(now);
        }
        return dropped;
    }

    /**
     * The website took a larger picture.
     *
     * @param seen the request's {@code seen}, the top-left frame: reported with it
     * @param published true when published (204), false when it waits for review (202)
     */
    public void pieceSent(String key, Picture.Seen seen, boolean published, long now) {
        Piece piece = piece(key);
        if (piece == null) {
            return;
        }
        if (piece.state() != Picture.State.ON_SITE) {
            piece.setState(published ? Picture.State.SENT : Picture.State.PENDING);
        }
        piece.setSentAt(now);
        MapPlace place = MapPlace.of(seen);
        if (place != null) {
            piece.reported(place);
        }
        changed(now);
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
                Piece piece = piece(entry.id());
                if (piece != null) {
                    piece.reported(entry.place());
                }
            } else {
                Picture picture = picture(entry.id());
                if (picture != null) {
                    picture.reported(entry.place());
                }
            }
        }
        changed(now);
    }

    /** The website refused these places for good: they go without being reported. */
    public void placesDropped(List<PlaceQueue.Entry> refused) {
        places.remove(refused);
    }

    /** A picture that isn't forgotten, or {@code null}. */
    public @Nullable Picture picture(String hash) {
        load();
        Picture picture = pictures.get(hash);
        return picture == null || picture.state() == Picture.State.FORGOTTEN ? null : picture;
    }

    /** The picture of a map id, when the cache has it and it isn't forgotten. */
    public @Nullable Picture byMapId(int mapId) {
        load();
        String hash = byMapId.get(mapId);
        return hash == null ? null : picture(hash);
    }

    /** Whether a picture was forgotten: it isn't collected again. */
    public boolean isForgotten(String hash) {
        load();
        Picture picture = pictures.get(hash);
        return picture != null && picture.state() == Picture.State.FORGOTTEN;
    }

    /** The pictures, newest first; forgotten ones left out. */
    public List<Picture> pictures() {
        load();
        return pictures.values().stream()
                .filter(picture -> picture.state() != Picture.State.FORGOTTEN)
                .sorted(Comparator.comparingLong(Picture::firstSeen).reversed())
                .toList();
    }

    /** The listed shop's item a trade window offered a map id as, or {@code null}. */
    public @Nullable Link offered(int mapId) {
        load();
        return offered.get(mapId);
    }

    /** A picture's indices, from memory or its file; {@code null} when it can't be read. */
    public byte @Nullable [] colors(String hash) {
        byte[] colors = unsaved.get(hash);
        if (colors != null) {
            return colors.clone();
        }
        try {
            return MapColors.inflate(Files.readAllBytes(file(hash)));
        } catch (IOException | IllegalArgumentException e) {
            LOG.debug("Map art picture {} not read: {}", hash, e.toString());
            return null;
        }
    }

    /** Saves when a change is {@link #SAVE_DELAY_MS} old. */
    public void saveIfDue(long now) {
        if (dirty && now - changedAt >= SAVE_DELAY_MS) {
            save();
        }
    }

    /** Writes the index and the new pictures' files (on the io executor). */
    public void save() {
        if (!dirty) {
            return;
        }
        dirty = false;
        String index = toJson().toString();
        Map<String, byte[]> written = new HashMap<>(unsaved);
        io.execute(() -> write(index, written));
    }

    private void write(String index, Map<String, byte[]> written) {
        try {
            Files.createDirectories(folder.resolve(PICTURES));
            for (Map.Entry<String, byte[]> picture : written.entrySet()) {
                Files.write(file(picture.getKey()), MapColors.deflate(picture.getValue()));
                unsaved.remove(picture.getKey(), picture.getValue());
            }
            Path temporary = folder.resolve(INDEX + ".tmp");
            Files.writeString(temporary, index, StandardCharsets.UTF_8);
            Files.move(temporary, folder.resolve(INDEX), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.warn("Could not save the map art pictures in {}", folder, e);
        }
    }

    private JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("v", VERSION);
        JsonArray list = new JsonArray();
        pictures.values().forEach(picture -> list.add(picture.toJson()));
        json.add("pictures", list);
        JsonArray maps = new JsonArray();
        for (Map.Entry<Integer, Link> entry : offered.entrySet()) {
            JsonObject map = entry.getValue().toJson();
            map.addProperty("id", entry.getKey());
            maps.add(map);
        }
        json.add("offered", maps);
        JsonArray walls = new JsonArray();
        pieces.values().forEach(piece -> walls.add(piece.toJson()));
        json.add("pieces", walls);
        json.add("frames", frames.toJson());
        return json;
    }

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path index = folder.resolve(INDEX);
        if (!Files.exists(index)) {
            return;
        }
        try {
            JsonObject json = JsonParser.parseString(Files.readString(index, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (json.get("v").getAsInt() != VERSION) {
                LOG.warn("Map art index {} is of another version: starting afresh", index);
                return;
            }

            for (JsonElement element : json.getAsJsonArray("pictures")) {
                Picture picture = Picture.fromJson(element);
                if (picture != null) {
                    pictures.put(picture.hash(), picture);
                    picture.mapIds().forEach(id -> byMapId.put(id, picture.hash()));
                }
            }
            JsonArray maps = json.getAsJsonArray("offered");
            if (maps != null) {
                for (JsonElement element : maps) {
                    Link link = Link.fromJson(element);
                    if (link != null) {
                        offered.put(element.getAsJsonObject().get("id").getAsInt(), link);
                    }
                }
            }
            frames.load(json.get("frames"));
            JsonArray walls = json.getAsJsonArray("pieces");
            if (walls != null) {
                for (JsonElement element : walls) {
                    Piece piece = Piece.fromJson(element);
                    if (piece != null) {
                        pieces.put(piece.key(), piece);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Could not read the map art index {}: starting afresh", index, e);
        }
    }

    private void link(Picture picture, Link link, long now) {
        picture.setLink(link);
        changed(now);
    }

    /** Past the limit, the oldest pictures that are neither linked, sent nor a larger picture's go. */
    private void prune() {
        int over = pictures.size() - maxPictures;
        if (over <= 0) {
            return;
        }
        Set<String> inPieces = pieceHashes();
        List<Picture> oldest = pictures.values().stream()
                .filter(picture -> !picture.isKept() && !inPieces.contains(picture.hash()))
                .sorted(Comparator.comparingLong(Picture::lastSeen))
                .limit(over)
                .toList();
        List<Path> files = new ArrayList<>();
        for (Picture picture : oldest) {
            pictures.remove(picture.hash());
            unsaved.remove(picture.hash());
            picture.mapIds().forEach(id -> byMapId.remove(id, picture.hash()));
            files.add(file(picture.hash()));
        }
        io.execute(() -> files.forEach(MapArtCache::delete));
    }

    private void changed(long now) {
        revision++;
        if (!dirty) {
            changedAt = now;
        }
        dirty = true;
    }

    /** Counts the changes: a different number means something changed since. */
    public long revision() {
        return revision;
    }

    private Path file(String hash) {
        return folder.resolve(PICTURES).resolve(hash + ".bin");
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOG.debug("Could not delete {}: {}", file, e.toString());
        }
    }

    /** How many pictures it holds, forgotten ones included (for tests). */
    int size() {
        load();
        return pictures.size();
    }
}
