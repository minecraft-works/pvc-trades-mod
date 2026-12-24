package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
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
import com.minecraftworks.pvctrades.sync.SyncApi;

/** {@link MapArtSendQueue#fillIfDue}: looks only after a change or when a time it waited for came. */
class MapArtSendQueueFillTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);
    private static final long SETTLED = MapArtSendQueue.SETTLE_MS;

    @TempDir
    Path folder;

    /** The Worker: answers as told, in order, published when nothing was told. */
    private static final class FakeApi implements MapArtSendQueue.Api {
        final Deque<CompletableFuture<Boolean>> answers = new ArrayDeque<>();
        final List<String> paths = new ArrayList<>();
        final List<Long> pieceAt = new ArrayList<>();
        long now;

        @Override
        public CompletableFuture<Boolean> picture(JsonObject body) {
            return answer("map-art");
        }

        @Override
        public CompletableFuture<Boolean> piece(JsonObject body) {
            pieceAt.add(now);
            return answer("map-art/piece");
        }

        private CompletableFuture<Boolean> answer(String path) {
            paths.add(path);
            CompletableFuture<Boolean> next = answers.poll();
            return next == null ? CompletableFuture.completedFuture(true) : next;
        }

        void refuse(int status, String... missing) {
            answers.add(CompletableFuture.failedFuture(
                    new SyncApi.SyncApiException(status, "refused", Arrays.asList(missing))));
        }

        void unreachable() {
            answers.add(CompletableFuture.failedFuture(new IOException("unreachable")));
        }
    }

    private final FakeApi api = new FakeApi();
    private MapArtCache cache;
    private MapArtSendQueue queue;
    /** How many times {@link MapArtSendQueue#fillIfDue} looked. */
    private int looks;

    private List<String> pictures(int count) {
        cache = Caches.open(folder);
        queue = new MapArtSendQueue(
                cache, Caches.colors(cache, folder), new RequestPacer(), Runnable::run, outcome -> {});
        List<String> hashes = new ArrayList<>();
        for (int seed = 1; seed <= count; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (4 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed, "", FRAME), colors, seed);
            hashes.add(hash);
        }
        return hashes;
    }

    /** Ticks every 100 ms from {@code from} to {@code to}, and asks to fill once a second, as the game looks. */
    private void run(long from, long to) {
        for (long now = from; now <= to; now += 100) {
            api.now = now;
            if (now % 1_000 == 0 && queue.fillIfDue(now)) {
                looks++;
            }
            queue.tick(now, api);
        }
    }

    private Piece.Layout wall(List<String> hashes) {
        return new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 0)));
    }

    @Test
    void looksOnlyWhenTheCacheChanged() {
        List<String> hashes = pictures(1);

        assertTrue(queue.fillIfDue(0));
        assertTrue(queue.isQueued(hashes.getFirst()));
        for (long now = 1_000; now <= 60_000; now += 1_000) {
            assertFalse(queue.fillIfDue(now));
        }

        byte[] colors = new byte[MapColors.SIZE];
        Arrays.fill(colors, (byte) 9);
        cache.see(new MapArtCache.Sighting(MapColors.hash(colors), 7, "", FRAME), colors, 61_000);
        assertTrue(queue.fillIfDue(61_000));
        assertEquals(2, queue.waiting());
        assertFalse(queue.fillIfDue(62_000));
    }

    @Test
    void aWallIsQueuedOnceItHasSettledWithNothingElseChanging() {
        List<String> hashes = pictures(2);
        cache.sent(hashes.get(0), null, true, 0);
        cache.sent(hashes.get(1), null, true, 0);
        Piece.Layout wall = wall(hashes);
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 1_000);

        assertTrue(queue.fillIfDue(1_000));
        assertFalse(queue.isQueued(wall.key()));
        assertFalse(queue.fillIfDue(1_000 + SETTLED - 1));
        assertTrue(queue.fillIfDue(1_000 + SETTLED));
        assertTrue(queue.isQueued(wall.key()));
        assertFalse(queue.fillIfDue(1_000 + SETTLED + 1_000));
    }

    @Test
    void aPictureThatCouldNotBeSentIsQueuedAgainWhenItsRetryTimeComes() {
        List<String> hashes = pictures(1);
        for (int i = 0; i < MapArtSendQueue.TRIES; i++) {
            api.unreachable();
        }

        run(0, 2 * MapArtSendQueue.RETRY_MS + 5_000);
        assertNotNull(queue.failure(hashes.getFirst()));
        assertEquals(0, queue.waiting());
        int before = looks;

        // Nothing changes: no look until the retry time, then one that queues it and sends it
        run(2 * MapArtSendQueue.RETRY_MS + 5_100, MapArtSendQueue.FAILED_RETRY_MS);
        assertEquals(before, looks);
        assertEquals(MapArtSendQueue.TRIES, api.paths.size());
        run(MapArtSendQueue.FAILED_RETRY_MS + 100, 2 * MapArtSendQueue.FAILED_RETRY_MS);

        assertEquals(MapArtSendQueue.TRIES + 1, api.paths.size());
        assertEquals(before + 2, looks);
        assertEquals(Picture.State.SENT, cache.picture(hashes.getFirst()).state());
    }

    @Test
    void aWallWhoseMapsTheServerKeepsMissingIsQueuedAgainWhenItsHoldEnds() {
        List<String> hashes = pictures(2);
        Piece.Layout wall = wall(hashes);
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);
        cache.sent(hashes.get(0), null, true, 0);
        cache.sent(hashes.get(1), null, true, 0);
        for (int round = 0; round <= MapArtSendQueue.CONFLICT_TRIES; round++) {
            api.refuse(409, hashes.get(0));
            api.answers.add(CompletableFuture.completedFuture(true));
        }

        run(SETTLED, SETTLED + 60_000);
        // Held after its fourth 409: nothing is asked until then
        long heldAt = api.pieceAt.getLast();
        assertEquals(MapArtSendQueue.CONFLICT_TRIES + 1, api.pieceAt.size());
        assertEquals(Picture.State.NEW, cache.piece(wall.key()).state());

        int before = looks;
        run(SETTLED + 60_100, heldAt + MapArtSendQueue.FAILED_RETRY_MS - 1_000);
        assertEquals(before, looks);
        assertEquals(MapArtSendQueue.CONFLICT_TRIES + 1, api.pieceAt.size());
        run(heldAt + MapArtSendQueue.FAILED_RETRY_MS - 900, heldAt + MapArtSendQueue.FAILED_RETRY_MS + 10_000);

        assertEquals(MapArtSendQueue.CONFLICT_TRIES + 2, api.pieceAt.size());
        assertTrue(api.pieceAt.getLast() >= heldAt + MapArtSendQueue.FAILED_RETRY_MS);
        assertEquals(Picture.State.SENT, cache.piece(wall.key()).state());
    }
}
