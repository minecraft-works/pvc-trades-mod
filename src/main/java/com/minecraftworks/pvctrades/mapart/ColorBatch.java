package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;

/**
 * The pictures' colours for work that needs many of them at once on the client thread (the seams of walls, names
 * read the other way round), without reading the disk there. The work runs on the colours in memory; when it missed
 * any, its result is thrown away and the missing pictures are read ({@link MapArtColors#get}) and held here until the
 * work runs whole: the caller asks again later. Used on the client thread.
 */
public final class ColorBatch implements Function<String, byte @Nullable []> {
    private final MapArtColors colors;
    /** Pictures read for the work, {@code null} for one that can't be read: held until it ran whole. */
    private final Map<String, byte @Nullable []> held = new HashMap<>();
    /** The pictures the work asked for in this run and didn't get. */
    private final Set<String> missed = new LinkedHashSet<>();

    /** The pictures being read. */
    private final Set<String> reading = new HashSet<>();
    /**
     * The colours from memory the work on its way got: each picture is copied once a run, not at each of its seams (a
     * wall's look asked for the same 16 KB many times).
     */
    private final Map<String, byte[]> taken = new HashMap<>();

    public ColorBatch(MapArtColors colors) {
        this.colors = colors;
    }

    /** A picture's colours for the work: held, or in memory now; {@code null} (and missed) otherwise. */
    @Override
    public byte @Nullable [] apply(String hash) {
        if (held.containsKey(hash)) {
            return held.get(hash);
        }
        byte[] found = taken.get(hash);
        if (found == null) {
            found = colors.now(hash);
            if (found == null) {
                missed.add(hash);
            } else {
                taken.put(hash, found);
            }
        }
        return found;
    }

    /**
     * Runs work that reads colours through this batch.
     *
     * @return its result, or {@code null} when it missed pictures (thrown away; they are read for the next run)
     */
    public <T> @Nullable T run(Supplier<T> work) {
        missed.clear();
        T result;
        try {
            result = work.get();
        } finally {
            taken.clear();
        }
        if (missed.isEmpty()) {
            if (reading.isEmpty()) {
                held.clear();
            }
            return result;
        }
        List<String> missing = new ArrayList<>(missed);
        missed.clear();
        for (String hash : missing) {
            if (reading.add(hash)) {
                colors.get(hash, found -> {
                    reading.remove(hash);
                    held.put(hash, found);
                });
            }
        }
        return null;
    }
}
