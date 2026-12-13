package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

/** The send queue with pictures only on disk: their colours are read off the client thread first. */
class MapArtSendQueueReadTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);

    @TempDir
    Path folder;

    private final List<JsonObject> sent = new ArrayList<>();
    private final MapArtSendQueue.Api api = new MapArtSendQueue.Api() {
        @Override
        public CompletableFuture<Boolean> picture(JsonObject body) {
            sent.add(body);
            return CompletableFuture.completedFuture(true);
        }

        @Override
        public CompletableFuture<Boolean> piece(JsonObject body) {
            return picture(body);
        }
    };

    @Test
    void aPictureOnDiskIsReadBeforeItIsSentAndOneGoneFails() throws Exception {
        MapArtCache cache = Caches.open(folder);
        List<String> hashes = new ArrayList<>();
        for (int seed = 1; seed <= 2; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (4 + seed));
            hashes.add(MapColors.hash(colors));
            cache.see(new MapArtCache.Sighting(hashes.getLast(), seed, "", FRAME), colors, seed);
        }
        cache.save();
        Files.delete(folder.resolve("pictures").resolve(hashes.getFirst() + ".bin"));
        Deque<Runnable> clientThread = new ArrayDeque<>();
        MapArtColors colors =
                new MapArtColors(cache::unsaved, new MapArtFiles(folder, Runnable::run)::read, clientThread::add);
        MapArtSendQueue queue = new MapArtSendQueue(cache, colors, new RequestPacer(), Runnable::run, outcome -> {});
        queue.fill(0);

        queue.tick(0, api);
        queue.tick(100, api);
        assertTrue(sent.isEmpty());
        clientThread.poll().run();
        queue.tick(200, api);
        assertEquals(1, sent.size());
        assertEquals(2, sent.getFirst().getAsJsonObject("map").get("id").getAsInt());

        // The other one's file went: it fails once its read came back empty
        queue.tick(2_700, api);
        assertNull(queue.failure(hashes.getFirst()));
        clientThread.poll().run();
        queue.tick(2_800, api);
        assertEquals("Its picture is no longer on disk.", queue.failure(hashes.getFirst()));
        assertEquals(1, sent.size());
    }
}
