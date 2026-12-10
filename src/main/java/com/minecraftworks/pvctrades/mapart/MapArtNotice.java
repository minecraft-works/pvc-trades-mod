package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * When to tell the player about new pictures: a wall of frames arrives at once, so it waits {@link #WAIT_MS}
 * for more after the first, and speaks at most every {@link #GAP_MS}. A larger picture counts as one.
 */
public final class MapArtNotice {
    /** How long it waits for more pictures after the first new one. */
    public static final long WAIT_MS = 5_000;
    /** Least time between two notices. */
    public static final long GAP_MS = 30_000;

    /**
     * What to tell about.
     *
     * @param pictures hashes of the new pictures
     * @param pieces keys of the new larger pictures
     */
    public record Due(Set<String> pictures, Set<String> pieces) {
        public static final Due NONE = new Due(Set.of(), Set.of());

        public boolean isEmpty() {
            return pictures.isEmpty() && pieces.isEmpty();
        }
    }

    private final Set<String> waitingPictures = new LinkedHashSet<>();
    private final Set<String> waitingPieces = new LinkedHashSet<>();
    private long firstAt;
    private long lastShown = Long.MIN_VALUE;

    /** Pictures new to the cache came in. */
    public void arrived(Collection<String> hashes, long now) {
        add(waitingPictures, hashes, now);
    }

    /** Larger pictures new to the cache were found. */
    public void arrivedPieces(Collection<String> keys, long now) {
        add(waitingPieces, keys, now);
    }

    private void add(Set<String> waiting, Collection<String> values, long now) {
        if (values.isEmpty()) {
            return;
        }
        if (!isWaiting()) {
            firstAt = now;
        }
        waiting.addAll(values);
    }

    /** Whether new pictures wait to be told: the website's index is worth fetching for their counts. */
    public boolean isWaiting() {
        return !waitingPictures.isEmpty() || !waitingPieces.isEmpty();
    }

    /**
     * What to tell about now, and forgets it; {@link Due#NONE} when it isn't time yet.
     *
     * @param now the clock, in milliseconds
     */
    public Due due(long now) {
        if (!isWaiting() || now - firstAt < WAIT_MS || (lastShown != Long.MIN_VALUE && now - lastShown < GAP_MS)) {
            return Due.NONE;
        }
        lastShown = now;
        Due due = new Due(Set.copyOf(waitingPictures), Set.copyOf(waitingPieces));
        clear();
        return due;
    }

    /** Drops what waits, e.g. on leaving the server. */
    public void clear() {
        waitingPictures.clear();
        waitingPieces.clear();
    }

    /**
     * The words for what came, as the cache has it now: forgotten pictures and those the website shows already left
     * out, a larger picture counted once (its maps not again), "for sale here" the pictures linked to a listed shop's
     * item.
     *
     * @return the words, or {@code null} when nothing is left to tell
     */
    public static @Nullable String text(MapArtCache cache, Due due) {
        List<Piece> pieces = new ArrayList<>();
        Set<String> inPieces = new HashSet<>();
        for (String key : due.pieces()) {
            Piece piece = cache.piece(key);
            if (piece != null && piece.state() != Picture.State.ON_SITE) {
                pieces.add(piece);
                inPieces.addAll(piece.layout().hashes());
            }
        }
        int pictures = 0;
        int forSale = 0;
        for (String hash : due.pictures()) {
            Picture picture = cache.picture(hash);
            if (picture == null || picture.state() == Picture.State.ON_SITE || inPieces.contains(hash)) {
                continue;
            }
            pictures++;
            if (picture.isLinked()) {
                forSale++;
            }
        }
        int total = pictures + pieces.size();
        return total == 0 ? null : text(total, pieces.size(), forSale);
    }

    /**
     * The notice's words, e.g. "6 new map art pictures (1 larger picture, 4 for sale here)."
     *
     * @param total the new pictures the website doesn't show, a larger picture counted once
     * @param pieces how many of them are larger pictures
     * @param forSale how many are linked to a listed shop's item
     */
    public static String text(int total, int pieces, int forSale) {
        String pictures = total + " new map art " + (total == 1 ? "picture" : "pictures");
        List<String> parts = new ArrayList<>();
        if (pieces > 0) {
            parts.add(pieces + (pieces == 1 ? " larger picture" : " larger pictures"));
        }
        if (forSale > 0) {
            parts.add(forSale + " for sale here");
        }
        return parts.isEmpty() ? pictures + "." : pictures + " (" + String.join(", ", parts) + ").";
    }
}
