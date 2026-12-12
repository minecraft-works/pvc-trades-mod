package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.sync.SyncApi;

class MapArtBundleQueueTest {
    private static final Position ANN = new Position(-71, 51, 50, Position.OVERWORLD);
    private static final Position BOB = new Position(10, 64, 10, Position.OVERWORLD);

    private final RequestPacer pacer = new RequestPacer();
    private final MapArtBundleQueue queue = new MapArtBundleQueue(pacer, Runnable::run);
    private final Deque<CompletableFuture<Boolean>> answers = new ArrayDeque<>();
    private final List<JsonObject> sent = new ArrayList<>();

    /** The Worker: answers as told, in order, published when nothing was told. */
    private CompletableFuture<Boolean> send(JsonObject body) {
        sent.add(body);
        CompletableFuture<Boolean> next = answers.poll();
        return next == null ? CompletableFuture.completedFuture(true) : next;
    }

    private void refuse(int status) {
        answers.add(CompletableFuture.failedFuture(new SyncApi.SyncApiException(status, "refused", List.of())));
    }

    private static MapArtBundleReport report(Position shop, int maps) {
        return MapArtBundleReport.of(shop, List.of(new MapArtBundleReport.Bundle("BUNDLE", "Garden", maps)));
    }

    @Test
    void sendsAShopsListOnceAndAgainWhenItChanges() {
        queue.offered(report(ANN, 4), 0);
        queue.offered(report(BOB, 2), 0);
        assertEquals(2, queue.waiting());
        queue.tick(0, null);
        assertTrue(sent.isEmpty());

        queue.tick(0, this::send);
        // The pacer lets one through every 2.5 s
        queue.tick(1_000, this::send);
        assertEquals(1, sent.size());
        queue.tick(RequestPacer.GAP_MS, this::send);
        assertEquals(2, sent.size());
        assertEquals(-71, sent.getFirst().get("x").getAsInt());

        // The same list again (another window opening) isn't news; a changed one is
        queue.offered(report(ANN, 4), 10_000);
        queue.tick(10_000, this::send);
        assertEquals(2, sent.size());
        queue.offered(report(ANN, 5), 20_000);
        queue.tick(20_000, this::send);
        assertEquals(3, sent.size());
        assertEquals(0, queue.waiting());
    }

    @Test
    void triesAgainAfterAFailureAndDropsARefusedList() {
        answers.add(CompletableFuture.failedFuture(new IOException("unreachable")));
        queue.offered(report(ANN, 4), 0);
        queue.tick(0, this::send);
        assertEquals(1, queue.waiting());
        queue.tick(MapArtBundleQueue.RETRY_MS - 1, this::send);
        assertEquals(1, sent.size());
        queue.tick(MapArtBundleQueue.RETRY_MS, this::send);
        assertEquals(2, sent.size());

        // 429: the pacer waits, then it goes again
        refuse(429);
        queue.offered(report(BOB, 1), 100_000);
        queue.tick(100_000, this::send);
        queue.tick(100_000 + RequestPacer.TOO_MANY_WAIT_MS - 1, this::send);
        assertEquals(3, sent.size());
        queue.tick(100_000 + RequestPacer.TOO_MANY_WAIT_MS, this::send);
        assertEquals(4, sent.size());

        // 400: dropped, and the same list isn't sent again
        refuse(400);
        queue.offered(report(ANN, 9), 200_000);
        queue.tick(200_000, this::send);
        queue.offered(report(ANN, 9), 300_000);
        queue.tick(300_000, this::send);
        assertEquals(5, sent.size());
        assertEquals(0, queue.waiting());
    }

    @Test
    void anAccountThatMayNotSendStopsItForTheSession() {
        refuse(403);
        queue.offered(report(ANN, 4), 0);
        queue.offered(report(BOB, 4), 0);
        queue.tick(0, this::send);

        assertTrue(queue.isStopped());
        assertEquals(0, queue.waiting());
        queue.offered(report(BOB, 5), 10_000);
        queue.tick(10_000, this::send);
        assertEquals(1, sent.size());
        assertFalse(new MapArtBundleQueue(pacer, Runnable::run).isStopped());
    }
}
