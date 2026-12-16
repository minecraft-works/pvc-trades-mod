package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

/**
 * Pictures' colours for the client thread, which never reads the disk: those not written yet come from memory (the
 * cache's {@link MapArtCache#unsaved}), the {@link #RECENT} read last from a small memory of their own, and any other
 * is read on the io executor ({@link MapArtFiles#read}) and handed back on the client thread. Used on the client
 * thread.
 */
public final class MapArtColors {
    /** Pictures kept after they were read (16 KB each): the send queue's next one, a preview, a wall's seams. */
    static final int RECENT = 32;

    private final Function<String, byte @Nullable []> unsaved;
    private final Function<String, CompletableFuture<byte @Nullable []>> read;
    private final Executor clientThread;
    private final Map<String, byte[]> recent = new LinkedHashMap<>(RECENT, 0.75f, true);
    /** The reads on their way, with who waits for each. */
    private final Map<String, List<Consumer<byte @Nullable []>>> reading = new HashMap<>();

    /**
     * @param unsaved a picture's colours while its file isn't written, else {@code null} (any thread)
     * @param read a picture's colours from its file, {@code null} when it can't be read (off the client thread)
     * @param clientThread where the answers are handed
     */
    public MapArtColors(
            Function<String, byte @Nullable []> unsaved,
            Function<String, CompletableFuture<byte @Nullable []>> read,
            Executor clientThread) {
        this.unsaved = unsaved;
        this.read = read;
        this.clientThread = clientThread;
    }

    /** A picture's colours when they are in memory now (a copy), else {@code null}: {@link #get} reads them. */
    public byte @Nullable [] now(String hash) {
        byte[] colors = unsaved.apply(hash);
        if (colors == null) {
            colors = recent.get(hash);
        }
        return colors == null ? null : colors.clone();
    }

    /**
     * Hands a picture's colours over: at once when they are in memory, else once read (on the client thread);
     * {@code null} when its file can't be read.
     */
    public void get(String hash, Consumer<byte @Nullable []> then) {
        byte[] colors = now(hash);
        if (colors != null) {
            then.accept(colors);
            return;
        }
        List<Consumer<byte @Nullable []>> waiting = reading.get(hash);
        if (waiting != null) {
            waiting.add(then);
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(then);
        reading.put(hash, waiting);
        CompletableFuture<?> unused =
                read.apply(hash).whenCompleteAsync((found, error) -> arrived(hash, found), clientThread);
    }

    private void arrived(String hash, byte @Nullable [] found) {
        if (found != null) {
            recent.put(hash, found);
            while (recent.size() > RECENT) {
                recent.remove(recent.keySet().iterator().next());
            }
        }
        List<Consumer<byte @Nullable []>> waiting = reading.remove(hash);
        if (waiting == null) {
            return;
        }
        for (Consumer<byte @Nullable []> then : waiting) {
            then.accept(found == null ? null : found.clone());
        }
    }
}
