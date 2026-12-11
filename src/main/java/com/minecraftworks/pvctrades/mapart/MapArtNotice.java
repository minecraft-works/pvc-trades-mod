package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The chat's one short line about map art, however many pictures come: what was found and sent since the last line,
 * after {@link #WAIT_MS} for more, at most every {@link #GAP_MS}. A larger picture counts as one.
 */
public final class MapArtNotice {
    /** How long it waits for more after the first news. */
    public static final long WAIT_MS = 5_000;
    /** Least time between two lines. */
    public static final long GAP_MS = 120_000;

    private final Set<String> pictures = new LinkedHashSet<>();
    private final Set<String> pieces = new LinkedHashSet<>();
    private int sent;
    private int pending;
    private int failed;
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
        started(now);
        pictures.addAll(hashes);
        pieces.addAll(keys);
    }

    /** The website took or refused a picture or larger picture. */
    public void sent(MapArtSendQueue.Outcome outcome, long now) {
        started(now);
        switch (outcome) {
            case PUBLISHED -> sent++;
            case PENDING -> pending++;
            case FAILED -> failed++;
        }
    }

    private void started(long now) {
        if (!hasNews()) {
            firstAt = now;
        }
    }

    private boolean hasNews() {
        return !pictures.isEmpty() || !pieces.isEmpty() || sent + pending + failed > 0;
    }

    /**
     * The line to show now, and forgets what it tells; {@code null} when it isn't time or there is nothing to tell
     * (new pictures the website shows already aren't news).
     *
     * @param sending whether more wait to be sent
     */
    public @Nullable String due(MapArtCache cache, boolean sending, long now) {
        if (!hasNews() || now - firstAt < WAIT_MS || (lastShown != Long.MIN_VALUE && now - lastShown < GAP_MS)) {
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
        String text = text(found, sent, pending, failed, sending);
        clear();
        if (text != null) {
            lastShown = now;
        }
        return text;
    }

    /** Drops what waits, e.g. on leaving the server. */
    public void clear() {
        pictures.clear();
        pieces.clear();
        sent = 0;
        pending = 0;
        failed = 0;
    }

    /**
     * The words, e.g. "Map art: 12 new, 40 sent, sending…"; {@code null} when there is nothing to tell.
     *
     * @param found new pictures, a larger picture counted once
     * @param sent published
     * @param pending waiting for review (an account the site owner doesn't trust yet)
     * @param failed refused or not reached
     * @param sending whether more wait to be sent
     */
    public static @Nullable String text(int found, int sent, int pending, int failed, boolean sending) {
        List<String> parts = new ArrayList<>();
        if (found > 0) {
            parts.add(found + " new");
        }
        if (sent > 0) {
            parts.add(sent + " sent");
        }
        if (pending > 0) {
            parts.add(pending + " waiting for review");
        }
        if (failed > 0) {
            parts.add(failed + " failed");
        }
        if (parts.isEmpty()) {
            return null;
        }
        return "Map art: " + String.join(", ", parts) + (sending ? ", sending…" : ".");
    }
}
