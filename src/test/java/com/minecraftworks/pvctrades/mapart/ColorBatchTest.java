package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class ColorBatchTest {
    private final Map<String, byte[]> unsaved = new HashMap<>();
    private final Map<String, byte[]> disk = new HashMap<>();
    private final List<String> reads = new ArrayList<>();
    private final Deque<Runnable> clientThread = new ArrayDeque<>();
    private final ColorBatch batch = new ColorBatch(new MapArtColors(unsaved::get, this::read, clientThread::add));

    private CompletableFuture<byte @Nullable []> read(String hash) {
        reads.add(hash);
        return CompletableFuture.completedFuture(disk.get(hash));
    }

    private static byte[] picture(int color) {
        byte[] picture = new byte[MapColors.SIZE];
        Arrays.fill(picture, (byte) color);
        return picture;
    }

    /** The work: the first byte of each picture, -1 for none. */
    private List<Integer> firstBytes(String... hashes) {
        List<Integer> bytes = new ArrayList<>();
        for (String hash : hashes) {
            byte[] colors = batch.apply(hash);
            bytes.add(colors == null ? -1 : (int) colors[0]);
        }
        return bytes;
    }

    @Test
    void workOnPicturesInMemoryRunsAtOnce() {
        unsaved.put("a", picture(5));

        assertEquals(List.of(5), batch.run(() -> firstBytes("a")));
        assertEquals(List.of(), reads);
    }

    @Test
    void workThatMissedPicturesWaitsUntilTheyAreRead() {
        unsaved.put("a", picture(5));
        disk.put("b", picture(6));

        assertNull(batch.run(() -> firstBytes("a", "b", "gone")));
        // Asked again before they came: still not whole, read only once
        assertNull(batch.run(() -> firstBytes("a", "b", "gone")));
        assertEquals(List.of("b", "gone"), reads);
        while (!clientThread.isEmpty()) {
            clientThread.poll().run();
        }

        assertEquals(List.of(5, 6, -1), batch.run(() -> firstBytes("a", "b", "gone")));
        assertEquals(List.of("b", "gone"), reads);
        assertArrayEquals(picture(6), batch.apply("b"));
    }

    @Test
    void whatWasHeldGoesOnceTheWorkRanWhole() {
        disk.put("b", picture(6));
        batch.run(() -> firstBytes("b"));
        clientThread.poll().run();
        assertEquals(List.of(6), batch.run(() -> firstBytes("b")));

        // Kept by the colours' own memory of the last pictures read, not held here any more
        assertEquals(List.of(6), batch.run(() -> firstBytes("b")));
        assertEquals(List.of("b"), reads);
    }

    @Test
    void aRunCopiesEachPictureOnce() {
        List<String> copied = new ArrayList<>();
        unsaved.put("a", picture(5));
        ColorBatch counting = new ColorBatch(new MapArtColors(
                hash -> {
                    copied.add(hash);
                    return unsaved.get(hash);
                },
                this::read,
                clientThread::add));

        counting.run(() -> List.of(counting.apply("a"), counting.apply("a"), counting.apply("a")));
        assertEquals(List.of("a"), copied);
        counting.run(() -> counting.apply("a"));
        assertEquals(List.of("a", "a"), copied, "a run's copies go with it");
    }
}
