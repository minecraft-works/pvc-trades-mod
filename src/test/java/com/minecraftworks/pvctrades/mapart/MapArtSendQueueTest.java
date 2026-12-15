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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.sync.SyncApi;

class MapArtSendQueueTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);
    private static final long SETTLED = MapArtSendQueue.SETTLE_MS;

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

    private final List<MapArtSendQueue.Outcome> outcomes = new ArrayList<>();
    private final RequestPacer pacer = new RequestPacer();
    private final FakeApi api = new FakeApi();

    private MapArtCache cache;
    private MapArtSendQueue queue;

    /** Pictures seen one a millisecond, the last the newest. */
    private List<String> pictures(int count) {
        cache = Caches.open(folder);
        queue = new MapArtSendQueue(cache, Caches.colors(cache, folder), pacer, Runnable::run, outcomes::add);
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

    /** Ticks every 100 ms from {@code from} to {@code to}, and fills the queue once a second, as the game does. */
    private void run(long from, long to) {
        for (long now = from; now <= to; now += 100) {
            if (now % 1_000 == 0) {
                queue.fill(now);
            }
            queue.tick(now, api);
        }
    }

    private int mapId(JsonObject body) {
        return body.getAsJsonObject("map").get("id").getAsInt();
    }

    @Test
    void sendsEverythingNewestFirstOneRequestEveryTwoAndAHalfSeconds() {
        List<String> hashes = pictures(5);

        queue.fill(0);
        queue.fill(0);
        assertEquals(5, queue.waiting());
        assertTrue(queue.isQueued(hashes.get(4)));
        run(0, 2_400);
        assertEquals(1, api.sent.size());
        assertEquals(5, mapId(api.sent.getFirst()));
        run(2_500, 9_999);
        assertEquals(4, api.sent.size());
        run(10_000, 20_000);

        assertEquals(5, api.sent.size());
        assertEquals(0, queue.waiting());
        assertEquals(
                5,
                outcomes.stream()
                        .filter(MapArtSendQueue.Outcome.PUBLISHED::equals)
                        .count());
        assertEquals(Picture.State.SENT, cache.picture(hashes.get(0)).state());
        // Sent: nothing more to queue
        queue.fill(20_000);
        assertEquals(0, queue.waiting());
    }

    @Test
    void skipsWhatTheWebsiteHasAndWaitsWhileItCannotSend() {
        List<String> hashes = pictures(2);
        cache.sent(hashes.get(0), null, true, 0);
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(hashes.get(0)), Map.of()), 0);

        queue.fill(0);
        queue.tick(0, null);
        assertTrue(api.sent.isEmpty());
        run(0, 5_000);

        assertEquals(1, api.sent.size());
        assertEquals(2, mapId(api.sent.getFirst()));
    }

    @Test
    void aPictureOnTheWebsiteOfferedInABundleIsSentAgainWithItsSlot() {
        String hash = pictures(1).getFirst();
        Position shop = new Position(-71, 51, 50, Position.OVERWORLD);
        Link single = Link.map(shop, "Garden 1", Link.Source.TRADE);
        cache.offer(1, single, 0);
        cache.sent(hash, single, true, 0);
        MapArtIndex index = new MapArtIndex(
                List.of(new MapArtIndex.Shop(
                        -71,
                        51,
                        50,
                        Position.OVERWORLD,
                        List.of(new MapArtIndex.Item("FILLED_MAP", "Garden 1", List.of(hash))))),
                Set.of(hash),
                Map.of());
        cache.markOnSite(index, 0);
        queue.fill(0);
        assertEquals(0, queue.waiting());

        // Its map id (known from a frame) is in a bundle a trade window offers: the slot is news to the website
        cache.offer(1, Link.bundle(shop, "RED_BUNDLE", "Garden", 2, 4, Link.Source.TRADE), 1_000);
        cache.markOnSite(index, 1_000);
        run(1_000, 1_000);

        JsonObject body = api.sent.getFirst();
        assertEquals("RED_BUNDLE", body.getAsJsonObject("item").get("type").getAsString());
        assertEquals(2, body.get("part").getAsInt());
        assertEquals(4, body.get("parts").getAsInt());
        assertEquals(Picture.State.ON_SITE, cache.picture(hash).state());
        queue.fill(2_000);
        assertEquals(0, queue.waiting());
    }

    @Test
    void aTooManyWaitsAMinuteAndGoesOn() {
        pictures(2);
        queue.fill(0);
        api.refuse(429);

        run(0, 0);
        assertEquals(1, api.sent.size());
        run(100, 59_900);
        assertEquals(1, api.sent.size());
        run(60_000, 62_500);

        assertEquals(3, api.sent.size());
        assertEquals(2, outcomes.size());
    }

    @Test
    void networkErrorsAreTriedThreeTimesThenThePictureWaitsAndGoesLater() {
        List<String> hashes = pictures(2);
        queue.fill(0);
        api.unreachable();
        api.unreachable();
        api.unreachable();

        run(0, 60_000);

        assertEquals(4, api.sent.size());
        assertEquals(Picture.State.NEW, cache.picture(hashes.get(1)).state());
        assertEquals("Could not reach the sync server; tried again later.", queue.failure(hashes.get(1)));
        assertNull(queue.failure(hashes.get(0)));
        assertEquals(List.of(MapArtSendQueue.Outcome.FAILED, MapArtSendQueue.Outcome.PUBLISHED), outcomes);
        assertEquals(0, queue.waiting());

        run(60_000 + MapArtSendQueue.FAILED_RETRY_MS, 70_000 + MapArtSendQueue.FAILED_RETRY_MS);

        assertEquals(5, api.sent.size());
        assertEquals(Picture.State.SENT, cache.picture(hashes.get(1)).state());
        assertNull(queue.failure(hashes.get(1)));
    }

    @Test
    void aRefusalFailsAtOnceWithItsReason() {
        List<String> hashes = pictures(1);
        queue.fill(0);
        api.refuse(400);

        run(0, 1_000);

        assertEquals(1, api.sent.size());
        assertEquals("Refused by the server (HTTP 400 refused).", queue.failure(hashes.getFirst()));
    }

    @Test
    void anAccountThatMayNotSendStopsSendingForTheSession() {
        pictures(3);
        queue.fill(0);
        api.refuse(403);

        run(0, 10_000);

        assertEquals(1, api.sent.size());
        assertTrue(queue.isStopped());
        assertEquals(0, queue.waiting());
        queue.fill(10_000);
        assertEquals(0, queue.waiting());
        assertTrue(outcomes.isEmpty());
    }

    @Test
    void aWallIsQueuedOnlyOnceAllItsMapsAreSent() {
        List<String> hashes = pictures(3);
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 1)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);

        queue.fill(SETTLED);
        // Its maps aren't sent yet: they go, it waits
        assertFalse(queue.isQueued(wall.key()));
        assertEquals(3, queue.waiting());
        run(SETTLED, SETTLED + 30_000);

        assertEquals(List.of("map-art", "map-art", "map-art", "map-art/piece"), api.paths);
        assertEquals(Picture.State.SENT, cache.piece(wall.key()).state());
    }

    @Test
    void a409SendsTheMissingMapsFirstAndTriesTheWallAgainNeverFailingIt() {
        List<String> hashes = pictures(2);
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 0)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);
        cache.sent(hashes.get(0), null, true, 0);
        cache.sent(hashes.get(1), null, true, 0);
        // The server lost a map twice, then has them
        api.refuse(409, hashes.get(0));
        api.answers.add(CompletableFuture.completedFuture(true));
        api.refuse(409, hashes.get(1));
        api.answers.add(CompletableFuture.completedFuture(true));

        run(SETTLED, SETTLED + 30_000);

        assertEquals(List.of("map-art/piece", "map-art", "map-art/piece", "map-art", "map-art/piece"), api.paths);
        assertEquals(Picture.State.SENT, cache.piece(wall.key()).state());
        assertNull(queue.failure(wall.key()));
        assertFalse(outcomes.contains(MapArtSendQueue.Outcome.FAILED));
    }

    @Test
    void aWallWhoseMapsFailedWaitsForThemInsteadOfFailing() {
        // RickMap: the bottom maps went, the top ones couldn't reach the server three times
        List<String> maps = pictures(4);
        Piece.Layout rick = new Piece.Layout(
                2,
                2,
                List.of(
                        new Piece.Cell(maps.get(3), 0),
                        new Piece.Cell(maps.get(2), 0),
                        new Piece.Cell(maps.get(1), 0),
                        new Piece.Cell(maps.get(0), 0)));
        cache.seePiece(new PieceDetector.Found(rick, "RickMap", 123, 71, -3443), Position.OVERWORLD, 0);
        for (int i = 0; i < 6; i++) {
            api.unreachable();
        }

        run(0, SETTLED + 60_000);

        assertEquals(Picture.State.NEW, cache.piece(rick.key()).state());
        assertFalse(queue.isQueued(rick.key()));
        assertNull(queue.failure(rick.key()));
        assertEquals(0, api.paths.stream().filter("map-art/piece"::equals).count());

        // Their retry time comes: the maps go, then the wall
        long later = SETTLED + 60_000 + MapArtSendQueue.FAILED_RETRY_MS;
        run(later, later + 30_000);

        assertEquals(Picture.State.SENT, cache.piece(rick.key()).state());
        assertEquals("map-art/piece", api.paths.getLast());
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
        assertTrue(cache.seePiece(new PieceDetector.Found(whole, "Napoleon", -45, 67, 54), Position.OVERWORLD, 100));
        assertNull(cache.piece(left.key()));
        // A column found again later is a part of the wall: not kept
        assertFalse(cache.seePiece(new PieceDetector.Found(right, "Napoleon", -44, 67, 54), Position.OVERWORLD, 200));

        queue.fill(SETTLED + 100);
        run(SETTLED + 100, SETTLED + 30_000);

        assertEquals(1, api.paths.stream().filter("map-art/piece"::equals).count());
        assertEquals(4, api.paths.stream().filter("map-art"::equals).count());
        JsonObject piece = api.sent.get(api.paths.indexOf("map-art/piece"));
        assertEquals(2, piece.get("width").getAsInt());
        assertEquals(Picture.State.SENT, cache.piece(whole.key()).state());
    }

    @Test
    void aWallSeenWholeAfterAPartWasSentIsSentAgainWhole() {
        List<String> maps = pictures(3);
        Piece.Layout part =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(maps.get(0), 0), new Piece.Cell(maps.get(1), 0)));
        Piece.Layout whole = new Piece.Layout(
                3,
                1,
                List.of(
                        new Piece.Cell(maps.get(0), 0),
                        new Piece.Cell(maps.get(1), 0),
                        new Piece.Cell(maps.get(2), 0)));
        cache.seePiece(new PieceDetector.Found(part, "", 0, 64, 0), Position.OVERWORLD, 0);
        queue.fill(SETTLED);
        run(SETTLED, SETTLED + 20_000);
        assertEquals(Picture.State.SENT, cache.piece(part.key()).state());

        cache.seePiece(new PieceDetector.Found(whole, "", 0, 64, 0), Position.OVERWORLD, SETTLED + 20_000);
        assertNull(cache.piece(part.key()));
        queue.fill(2 * SETTLED + 20_000);
        run(2 * SETTLED + 20_000, 2 * SETTLED + 40_000);

        assertEquals(2, api.paths.stream().filter("map-art/piece"::equals).count());
        assertEquals(3, api.sent.getLast().get("width").getAsInt());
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
}
