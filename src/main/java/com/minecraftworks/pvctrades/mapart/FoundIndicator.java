package com.minecraftworks.pvctrades.mapart;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * The HUD's "Map art: +3 found": what the scans saved that is new, counted while finds keep coming within
 * {@link #SHOW_MS} of each other, and shown until {@link #SHOW_MS} after the last. A larger picture counts once, its
 * maps not again. Used on one thread.
 */
public final class FoundIndicator {
    /** A find shows this long, and finds this close together add up. */
    public static final long SHOW_MS = 4_000;
    /** The line fades out over the last part of its time. */
    public static final long FADE_MS = 500;
    /** Sizes of larger pictures named at most; more are counted ("3 larger"). */
    private static final int MAX_SIZES = 2;

    private final Set<String> pictures = new LinkedHashSet<>();
    private final Map<String, Piece.Layout> pieces = new LinkedHashMap<>();
    private long last = Long.MIN_VALUE;

    /**
     * Pictures and larger pictures new to the cache (the caller leaves out what the website shows already).
     *
     * @return whether the line changed
     */
    public boolean found(Collection<String> hashes, Map<String, Piece.Layout> larger, long now) {
        if (hashes.isEmpty() && larger.isEmpty()) {
            return false;
        }
        if (!isShown(now)) {
            pictures.clear();
            pieces.clear();
        }
        pictures.addAll(hashes);
        pieces.putAll(larger);
        last = now;
        return true;
    }

    /** Whether the line shows now. */
    public boolean isShown(long now) {
        return last != Long.MIN_VALUE && now - last < SHOW_MS;
    }

    /** How opaque the line is now, 0–1: fully until its last {@link #FADE_MS}. */
    public float opacity(long now) {
        if (!isShown(now)) {
            return 0;
        }
        long left = SHOW_MS - (now - last);
        return left >= FADE_MS ? 1 : (float) left / FADE_MS;
    }

    /** How many were found: each larger picture once, and the pictures that are no map of one. */
    public int count() {
        Set<String> inPieces = new HashSet<>();
        for (Piece.Layout layout : pieces.values()) {
            inPieces.addAll(layout.hashes());
        }
        int alone = 0;
        for (String hash : pictures) {
            if (!inPieces.contains(hash)) {
                alone++;
            }
        }
        return alone + pieces.size();
    }

    /** e.g. "Map art: +3 found", "Map art: +1 found (2×2)"; {@code null} when it doesn't show. */
    public @Nullable String text(long now) {
        if (!isShown(now)) {
            return null;
        }
        String line = "Map art: +" + count() + " found";
        if (pieces.isEmpty()) {
            return line;
        }
        if (pieces.size() > MAX_SIZES) {
            return line + " (" + pieces.size() + " larger)";
        }
        StringBuilder sizes = new StringBuilder();
        for (Piece.Layout layout : pieces.values()) {
            sizes.append(sizes.isEmpty() ? "" : ", ")
                    .append(layout.width())
                    .append('×')
                    .append(layout.height());
        }
        return line + " (" + sizes + ")";
    }
}
