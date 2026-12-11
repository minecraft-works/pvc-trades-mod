package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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

class MapArtSendQueueTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);

    @TempDir
    Path folder;

    /** The Worker: answers as told, in order, published when nothing was told. */
    private static final class FakeApi implements MapArtSendQueue.Api {
        final Deque<CompletableFuture<Boolean>> answers = new ArrayDeque<>();
        final List<JsonObject> sent = new ArrayList<>();
        final List<String> paths = new ArrayList<>();

        @Override
        public CompletableFuture<Boolean> picture(JsonObject body) {
            return answer("map-art", body);
        }

        @Override
        public CompletableFuture<Boolean> piece(JsonObject body) {
            return answer("map-art/piece", body);
        }

        private CompletableFuture<Boolean> answer(String path, JsonObject body) {
            sent.add(body);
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

    private final List<MapArtSendQueue.Result> results = new ArrayList<>();
    private final RequestPacer pacer = new RequestPacer();
    private final FakeApi api = new FakeApi();

    private MapArtCache cache;
    private MapArtSendQueue queue;

    private List<String> pictures(int count) {
        cache = new MapArtCache(folder, Runnable::run);
        queue = new MapArtSendQueue(cache, pacer, Runnable::run, results::add);
        List<String> hashes = new ArrayList<>();
        for (int seed = 1; seed <= count; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (4 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed, "", FRAME), colors, 0);
            hashes.add(hash);
        }
        return hashes;
    }

    /** Ticks every 100 ms from {@code from} to {@code to}. */
    private void run(long from, long to) {
        for (long now = from; now <= to; now += 100) {
            queue.tick(now, api);
        }
    }

    @Test
    void sendsOneRequestEveryTwoAndAHalfSecondsAndSaysOnceHowItWent() {
        List<String> hashes = pictures(5);

        assertEquals(5, queue.add(hashes, List.of()));
        assertEquals(0, queue.add(hashes, List.of()));
        assertTrue(queue.isRunning());
        assertTrue(queue.isQueued(hashes.get(4)));
        assertEquals("Adding 1 of 5…", queue.progress(0));
        run(0, 2_400);
        assertEquals(1, api.sent.size());
        assertEquals("Adding 2 of 5…", queue.progress(2_400));
        run(2_500, 9_999);
        assertEquals(4, api.sent.size());
        assertTrue(results.isEmpty());
        run(10_000, 20_000);

        assertEquals(5, api.sent.size());
        assertFalse(queue.isRunning());
        assertEquals(List.of(new MapArtSendQueue.Result(5, 0, 0, 0, 0)), results);
        assertEquals(
                "Added 5 map art pictures to PVC Trades.", results.getFirst().text());
        assertEquals(Picture.State.SENT, cache.picture(hashes.get(0)).state());
    }

    @Test
    void aTooManyWaitsAMinuteAndGoesOn() {
        List<String> hashes = pictures(2);
        queue.add(hashes, List.of());
        api.refuse(429);

        run(0, 0);
        assertEquals(1, api.sent.size());
        assertEquals("Waiting a minute (0 of 2)…", queue.progress(100));
        run(100, 59_900);
        assertEquals(1, api.sent.size());
        run(60_000, 62_500);

        assertEquals(3, api.sent.size());
        assertEquals(
                "Added 2 map art pictures to PVC Trades.", results.getFirst().text());
    }

    @Test
    void networkErrorsAreTriedThreeTimesThenThePictureFailsAndStaysNew() {
        List<String> hashes = pictures(2);
        queue.add(hashes, List.of());
        api.unreachable();
        api.unreachable();
        api.unreachable();

        run(0, 60_000);

        assertEquals(4, api.sent.size());
        assertEquals(Picture.State.NEW, cache.picture(hashes.get(0)).state());
        assertEquals("Could not reach the sync server.", queue.failure(hashes.get(0)));
        assertNull(queue.failure(hashes.get(1)));
        assertEquals(
                "Added 1 map art picture to PVC Trades, 1 failed.",
                results.getFirst().text());
    }

    @Test
    void aRefusalFailsAtOnceWithItsReason() {
        List<String> hashes = pictures(1);
        queue.add(hashes, List.of());
        api.refuse(400);

        run(0, 1_000);

        assertEquals(1, api.sent.size());
        assertEquals("Refused by the server (HTTP 400 refused).", queue.failure(hashes.getFirst()));
        assertEquals("Could not add 1 map art picture.", results.getFirst().text());
        // Added again: the old failure goes
        queue.add(hashes, List.of());
        assertNull(queue.failure(hashes.getFirst()));
    }

    @Test
    void cancelStopsAfterTheRequestOnItsWay() {
        List<String> hashes = pictures(4);
        queue.add(hashes, List.of());
        CompletableFuture<Boolean> slow = new CompletableFuture<>();
        api.answers.add(slow);

        run(0, 0);
        queue.cancel();
        assertTrue(queue.isRunning());
        slow.complete(false);

        assertFalse(queue.isRunning());
        assertEquals(1, api.sent.size());
        assertEquals(
                "Sent 1 map art picture to PVC Trades, waiting for review; stopped, 3 not added.",
                results.getFirst().text());
        assertEquals(Picture.State.PENDING, cache.picture(hashes.get(0)).state());
        assertEquals(Picture.State.NEW, cache.picture(hashes.get(3)).state());
    }

    @Test
    void aWallWhoseMapsAreAllQueuedGoesAfterThemAndA409SendsTheMissingMaps() {
        List<String> hashes = pictures(3);
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 0)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);
        cache.sent(hashes.get(0), null, true, 0);

        // Its one map not sent is queued: the wall joins
        assertEquals(2, queue.add(List.of(hashes.get(1)), List.of()));
        api.answers.add(CompletableFuture.completedFuture(true));
        api.refuse(409, hashes.get(0));

        run(0, 20_000);

        assertEquals(List.of("map-art", "map-art/piece", "map-art", "map-art/piece"), api.paths);
        assertEquals(Picture.State.SENT, cache.piece(wall.key()).state());
        assertEquals(
                "Added 2 map art pictures and 1 larger picture to PVC Trades.",
                results.getFirst().text());
    }

    @Test
    void aWallAddedOnItsOwnSendsItsMapsFirst() {
        List<String> hashes = pictures(2);
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 1)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);

        assertEquals(1, queue.add(List.of(), List.of(wall.key())));
        run(0, 10_000);

        assertEquals(List.of("map-art", "map-art", "map-art/piece"), api.paths);
        assertEquals(
                "Added 2 map art pictures and 1 larger picture to PVC Trades.",
                results.getFirst().text());
    }

    @Test
    void waitsWhileItCannotSendAndSkipsWhatWasForgotten() {
        List<String> hashes = pictures(2);
        queue.add(hashes, List.of());
        queue.tick(0, null);
        assertTrue(api.sent.isEmpty());
        cache.forget(hashes.get(0), 0);

        run(0, 5_000);

        assertEquals(1, api.sent.size());
        assertEquals(
                "Added 1 map art picture to PVC Trades.", results.getFirst().text());
    }

    @Test
    void placeReportsShareThePace() {
        pacer.used(0);
        assertFalse(pacer.ready(RequestPacer.GAP_MS - 1));
        assertTrue(pacer.ready(RequestPacer.GAP_MS));
        pacer.tooMany(RequestPacer.GAP_MS);
        assertFalse(pacer.ready(RequestPacer.TOO_MANY_WAIT_MS));
        assertTrue(new RequestPacer().ready(0));
    }

    @Test
    void aWallsColumnsFoundBeforeTheWholeWallAreNeverSent() {
        // Napoleon 0_0, 0_1, 1_0, 1_1: its two columns' frames came in a moment before the whole wall
        List<String> maps = pictures(4);
        Piece.Layout left =
                new Piece.Layout(1, 2, List.of(new Piece.Cell(maps.get(0), 0), new Piece.Cell(maps.get(1), 0)));
        Piece.Layout right =
                new Piece.Layout(1, 2, List.of(new Piece.Cell(maps.get(2), 0), new Piece.Cell(maps.get(3), 0)));
        Piece.Layout whole = new Piece.Layout(
                2,
                2,
                List.of(
                        new Piece.Cell(maps.get(0), 0),
                        new Piece.Cell(maps.get(2), 0),
                        new Piece.Cell(maps.get(1), 0),
                        new Piece.Cell(maps.get(3), 0)));
        cache.seePiece(new PieceDetector.Found(left, "Napoleon", -45, 67, 54), Position.OVERWORLD, 0);
        cache.seePiece(new PieceDetector.Found(right, "Napoleon", -44, 67, 54), Position.OVERWORLD, 0);
        // A column queued before the whole wall was found
        queue.add(List.of(), List.of(left.key()));
        run(0, 0);

        assertTrue(cache.seePiece(new PieceDetector.Found(whole, "Napoleon", -45, 67, 54), Position.OVERWORLD, 100));
        assertNull(cache.piece(left.key()));
        assertNull(cache.piece(right.key()));
        // A column found again later is a part of the wall: not kept
        assertFalse(cache.seePiece(new PieceDetector.Found(right, "Napoleon", -44, 67, 54), Position.OVERWORLD, 200));
        // Add all
        queue.add(List.of(), cache.pieces().stream().map(Piece::key).toList());
        run(100, 30_000);

        assertEquals(1, api.paths.stream().filter("map-art/piece"::equals).count());
        assertEquals(4, api.paths.stream().filter("map-art"::equals).count());
        JsonObject piece = api.sent.get(api.paths.indexOf("map-art/piece"));
        assertEquals(2, piece.get("width").getAsInt());
        assertEquals(2, piece.get("height").getAsInt());
        assertEquals(Picture.State.SENT, cache.piece(whole.key()).state());
    }
}
