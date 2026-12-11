package com.minecraftworks.pvctrades.mapart;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The chat's one short line about map art found, however many come: what the scans saved since the last line, after
 * {@link #WAIT_MS} for more, at most every {@link #GAP_MS}. A larger picture counts as one; what the website shows
 * already isn't news. Sending isn't told here: it goes on by itself.
 */
public final class MapArtNotice {
    /** How long it waits for more after the first find. */
    public static final long WAIT_MS = 5_000;
    /** Least time between two lines. */
    public static final long GAP_MS = 30_000;

    private final Set<String> pictures = new LinkedHashSet<>();
    private final Set<String> pieces = new LinkedHashSet<>();
    private long firstAt;
    private long lastShown = Long.MIN_VALUE;

    /**
     * Pictures and larger pictures new to the cache.
     *
     * @param hashes the pictures'
     * @param keys the larger pictures'
     */
    public void found(Collection<String> hashes, Collection<String> keys, long now) {
        if (hashes.isEmpty() && keys.isEmpty()) {
            return;
        }
        if (pictures.isEmpty() && pieces.isEmpty()) {
            firstAt = now;
        }
        pictures.addAll(hashes);
        pieces.addAll(keys);
    }

    /**
     * The line to show now, and forgets what it tells; {@code null} when it isn't time or there is nothing to tell
     * (new pictures the website shows already aren't news).
     */
    public @Nullable String due(MapArtCache cache, long now) {
        if ((pictures.isEmpty() && pieces.isEmpty())
                || now - firstAt < WAIT_MS
                || (lastShown != Long.MIN_VALUE && now - lastShown < GAP_MS)) {
            return null;
        }
        int found = 0;
        Set<String> inPieces = new HashSet<>();
        for (String key : pieces) {
            Piece piece = cache.piece(key);
            if (piece != null && piece.state() != Picture.State.ON_SITE) {
                found++;
                inPieces.addAll(piece.layout().hashes());
            }
        }
        for (String hash : pictures) {
            Picture picture = cache.picture(hash);
            if (picture != null && picture.state() != Picture.State.ON_SITE && !inPieces.contains(hash)) {
                found++;
            }
        }
        clear();
        if (found == 0) {
            return null;
        }
        lastShown = now;
        return text(found);
    }

    /** Drops what waits, e.g. on leaving the server. */
    public void clear() {
        pictures.clear();
        pieces.clear();
    }

    /** e.g. "Map art: 7 new found (saved)." */
    public static String text(int found) {
        return "Map art: " + found + " new found (saved).";
    }
}
