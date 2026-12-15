package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

class MapArtColorsTest {
    /** The pictures "on disk": read when the test lets the io thread run. */
    private final Map<String, byte[]> disk = new HashMap<>();

    private final Map<String, byte[]> unsaved = new HashMap<>();
    private final List<String> reads = new ArrayList<>();
    private final Deque<Runnable> io = new ArrayDeque<>();
    private final Deque<Runnable> clientThread = new ArrayDeque<>();
    private final MapArtColors colors = new MapArtColors(unsaved::get, this::read, clientThread::add);

    private CompletableFuture<byte @Nullable []> read(String hash) {
        reads.add(hash);
        CompletableFuture<byte @Nullable []> answer = new CompletableFuture<>();
        io.add(() -> answer.complete(disk.get(hash)));
        return answer;
    }

    private static byte[] picture(int color) {
        byte[] picture = new byte[MapColors.SIZE];
        Arrays.fill(picture, (byte) color);
        return picture;
    }

    private void runAll() {
        while (!io.isEmpty() || !clientThread.isEmpty()) {
            Runnable next = io.isEmpty() ? clientThread.poll() : io.poll();
            next.run();
        }
    }

    @Test
    void aPictureNotWrittenYetComesFromMemoryAtOnce() {
        unsaved.put("a", picture(5));
        List<byte @Nullable []> got = new ArrayList<>();

        colors.get("a", got::add);

        assertArrayEquals(picture(5), got.getFirst());
        assertArrayEquals(picture(5), colors.now("a"));
        assertNotSame(unsaved.get("a"), colors.now("a"));
        assertTrue(reads.isEmpty());
    }

    @Test
    void aPictureOnDiskIsReadOnceAndHandedBackOnTheClientThread() {
        disk.put("a", picture(6));
        List<byte @Nullable []> first = new ArrayList<>();
        List<byte @Nullable []> second = new ArrayList<>();

        assertNull(colors.now("a"));
        colors.get("a", first::add);
        colors.get("a", second::add);
        io.poll().run();
        assertTrue(first.isEmpty());
        clientThread.poll().run();

        assertEquals(List.of("a"), reads);
        assertArrayEquals(picture(6), first.getFirst());
        assertArrayEquals(picture(6), second.getFirst());
        // Kept a while: no second read
        assertArrayEquals(picture(6), colors.now("a"));
    }

    @Test
    void anUnreadablePictureIsNullAndReadAgainNextTime() {
        List<byte @Nullable []> got = new ArrayList<>();

        colors.get("gone", got::add);
        runAll();
        colors.get("gone", got::add);
        runAll();

        assertEquals(Arrays.asList(null, null), got);
        assertEquals(List.of("gone", "gone"), reads);
    }

    @Test
    void onlyTheLastPicturesReadAreKept() {
        for (int i = 0; i <= MapArtColors.RECENT; i++) {
            disk.put("p" + i, picture(4 + i));
            colors.get("p" + i, found -> {});
            runAll();
        }

        assertNull(colors.now("p0"));
        assertArrayEquals(picture(5), colors.now("p1"));
        assertArrayEquals(picture(4 + MapArtColors.RECENT), colors.now("p" + MapArtColors.RECENT));
    }
}
