package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.function.Predicate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import org.jspecify.annotations.Nullable;

/**
 * The larger pictures of a {@link MapArtCache}: found on walls or by their maps' names, kept unless a bigger one holds
 * their maps, and settled against the website's index. Used on the client thread, through the cache.
 */
final class MapArtPieces {
    /** Most larger pictures kept; past it the oldest not sent go. */
    static final int MAX_PIECES = 1_000;

    private final Map<String, Piece> pieces = new LinkedHashMap<>();
    private final PlaceQueue places;
    private final LongConsumer changed;

    /**
     * @param places gets the frame places of sent pieces seen far from where they were reported
     * @param changed told of every change, with the clock
     */
    MapArtPieces(PlaceQueue places, LongConsumer changed) {
        this.places = places;
        this.changed = changed;
    }

    /** See {@link MapArtCache#seePiece}. */
    boolean see(PieceDetector.Found found, String world, long now) {
        Piece.Layout layout = found.layout();
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, found.x(), found.y(), found.z(), world);
        Piece piece = pieces.get(layout.key());
        if (piece != null) {
            if (piece.state() == Picture.State.FORGOTTEN) {
                return false;
            }
            if (!found.name().isEmpty() && !found.name().equals(piece.name())) {
                piece.setName(found.name());
                changed.accept(now);
            }
            if (!seen.equals(piece.seen())) {
                piece.setSeen(seen);
                changed.accept(now);
                // Where it hangs decides whether it overlaps another: its pairs are looked at again
                dropPartsWith(piece, now);
                if (!pieces.containsKey(piece.key())) {
                    return false;
                }
            }
            if (now - piece.lastSeen() >= MapArtCache.LAST_SEEN_STEP_MS) {
                piece.setLastSeen(now);
                changed.accept(now);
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
     * maps it holds (a wall's columns found before the whole wall). The pieces kept so far hold no part of each
     * other ({@link #dropSubPieces} makes it so once after opening), so only the pairs with the new one are looked at:
     * one pass for whether it is a part, one for the pieces it holds.
     *
     * @return whether it was kept
     */
    private boolean keep(Piece piece, long now) {
        pieces.put(piece.key(), piece);
        changed.accept(now);
        dropPartsWith(piece, now);
        if (pieces.size() > MAX_PIECES) {
            pieces.values().stream()
                    .filter(old -> old.state() == Picture.State.NEW)
                    .min(Comparator.comparingLong(Piece::lastSeen))
                    .ifPresent(old -> pieces.remove(old.key()));
        }
        return pieces.containsKey(piece.key());
    }

    /**
     * Drops what a piece that is new or moved changes: itself when it is a part of another, and the pieces it holds
     * (also when it is a part itself: they go with it).
     */
    private void dropPartsWith(Piece piece, long now) {
        List<Piece> parts = new ArrayList<>();
        if (isSubPiece(piece)) {
            parts.add(piece);
        }
        for (Piece old : pieces.values()) {
            if (old.state() != Picture.State.FORGOTTEN && isPartOf(old, piece)) {
                parts.add(old);
            }
        }
        removeParts(parts, now);
    }

    /**
     * See {@link MapArtCache#seeNamePiece}.
     *
     * @param seen where its top-left map was seen: its place
     */
    boolean seeNamePiece(NamePieces.Found found, Picture.Seen seen, long now) {
        if (pieces.containsKey(found.layout().key())) {
            return false;
        }
        Set<String> hashes = found.layout().hashes();
        for (Piece known : pieces.values()) {
            boolean beaten = found.decisive()
                    && known.source() == Piece.Source.FRAME
                    && known.state() != Picture.State.FORGOTTEN
                    && !sameArrangement(known.layout(), found.layout());
            if (known.hashes().equals(hashes) && !beaten) {
                return false;
            }
        }
        Piece piece = new Piece(found.layout(), found.name(), seen, now, Piece.Source.NAME);
        piece.setNamesDecide(found.decisive());
        return keep(piece, now);
    }

    /** See {@link MapArtCache#isSubPiece}. */
    boolean isSubPiece(Piece piece) {
        for (Piece other : pieces.values()) {
            if (isPartOf(piece, other)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the first is a part of the second ({@link #isSubPiece}): the second is no other piece or forgotten. */
    private static boolean isPartOf(Piece piece, Piece other) {
        int maps = piece.maps();
        int otherMaps = other.maps();
        // The cheap checks first: most pairs share no maps
        return other != piece
                && otherMaps >= maps
                && other.state() != Picture.State.FORGOTTEN
                && other.hashes().containsAll(piece.hashes())
                && overlaps(piece, other)
                && (otherMaps > maps || beats(other, piece));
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

    /** See {@link MapArtCache#dropSubPieces}. */
    int dropSubPieces(long now) {
        List<Piece> parts = pieces.values().stream()
                .filter(piece -> piece.state() != Picture.State.FORGOTTEN && isSubPiece(piece))
                .toList();
        removeParts(parts, now);
        return parts.size();
    }

    private void removeParts(List<Piece> parts, long now) {
        parts.forEach(part -> pieces.remove(part.key()));
        if (!parts.isEmpty()) {
            changed.accept(now);
        }
    }

    /** See {@link MapArtCache#dropPieces}. */
    int drop(Predicate<Piece> fallsApart, long now) {
        int before = pieces.size();
        pieces.values().removeIf(piece -> piece.state() == Picture.State.NEW && fallsApart.test(piece));
        int dropped = before - pieces.size();
        if (dropped > 0) {
            changed.accept(now);
        }
        return dropped;
    }

    /** The pieces not sent yet that hold a picture that went: they go too. */
    void dropNewWith(String hash) {
        pieces.values()
                .removeIf(piece ->
                        piece.state() == Picture.State.NEW && piece.hashes().contains(hash));
    }

    /** A larger picture that isn't forgotten, or {@code null}. */
    @Nullable Piece piece(String key) {
        Piece piece = pieces.get(key);
        return piece == null || piece.state() == Picture.State.FORGOTTEN ? null : piece;
    }

    /** The larger pictures, newest first; forgotten ones left out. */
    List<Piece> list() {
        return pieces.values().stream()
                .filter(piece -> piece.state() != Picture.State.FORGOTTEN)
                .sorted(Comparator.comparingLong(Piece::firstSeen).reversed())
                .toList();
    }

    /** The pictures that are maps of a larger picture (not forgotten). */
    Set<String> hashes() {
        Set<String> hashes = new HashSet<>();
        for (Piece piece : pieces.values()) {
            if (piece.state() != Picture.State.FORGOTTEN) {
                hashes.addAll(piece.hashes());
            }
        }
        return hashes;
    }

    /** See {@link MapArtCache#pieceSent}. */
    void sent(String key, Picture.Seen seen, boolean published, long now) {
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
        changed.accept(now);
    }

    /** See {@link MapArtCache#markOnSite(MapArtIndex, long, long)}: the larger pictures' part. */
    void markOnSite(MapArtIndex index, long readAt, long now) {
        for (Piece piece : pieces.values()) {
            if (piece.state() == Picture.State.FORGOTTEN) {
                continue;
            }
            if (index.hasPiece(piece.key())) {
                if (piece.state() != Picture.State.ON_SITE || piece.isSettledOnSite()) {
                    piece.setState(Picture.State.ON_SITE);
                    piece.setRemovedOnSite(false);
                    piece.setCoveredBy(null);
                    changed.accept(now);
                }
                continue;
            }
            boolean wasShown = piece.state() == Picture.State.ON_SITE;
            if (wasShown) {
                // Gone from the website: never sent again by itself
                piece.setState(Picture.State.SENT);
                changed.accept(now);
            }
            if (piece.state() == Picture.State.SENT && !piece.isSettledOnSite() && readAt > piece.sentAt()) {
                settle(piece, index, readAt, wasShown, now);
            }
        }
    }

    /** A published piece the index doesn't show: covered by another, or removed once it had time to show. */
    private void settle(Piece piece, MapArtIndex index, long readAt, boolean wasShown, long now) {
        MapArtIndex.SitePiece cover = index.covering(piece.hashes());
        if (cover != null) {
            String name = cover.name().strip();
            piece.setCoveredBy(
                    name.isEmpty()
                            ? cover.layout().width() + "×" + cover.layout().height()
                            : name);
            changed.accept(now);
        } else if (wasShown || readAt - piece.sentAt() >= MapArtCache.ON_SITE_WITHIN_MS) {
            piece.setRemovedOnSite(true);
            changed.accept(now);
        }
    }

    /** The website took a frame place of one that isn't forgotten. */
    void reported(String id, MapPlace place) {
        Piece known = piece(id);
        if (known != null) {
            known.reported(place);
        }
    }

    JsonArray toJson() {
        JsonArray walls = new JsonArray();
        pieces.values().forEach(piece -> walls.add(piece.toJson()));
        return walls;
    }

    void load(@Nullable JsonArray walls) {
        if (walls == null) {
            return;
        }
        for (JsonElement element : walls) {
            Piece piece = Piece.fromJson(element);
            if (piece != null) {
                pieces.put(piece.key(), piece);
            }
        }
    }
}
