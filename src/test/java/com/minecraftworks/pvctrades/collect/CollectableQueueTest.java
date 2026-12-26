package com.minecraftworks.pvctrades.collect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.mapart.MapPlace;
import com.minecraftworks.pvctrades.mapart.RequestPacer;
import com.minecraftworks.pvctrades.sync.SyncApi;

class CollectableQueueTest {
    private static final SeenItem POOP =
            new SeenItem("BROWN_DYE", "Nerchius Poop", List.of("§5Pray to our only lord"), Map.of());
    private static final SeenItem TICKET =
            new SeenItem("PAPER", "Skip the Queue Ticket", List.of(), Map.of("minecraft:infinity", 69));
    private static final MapPlace WALL = new MapPlace(812, 70, -1204, "overworld");

    private final RequestPacer pacer = new RequestPacer();
    private final CollectableQueue queue = new CollectableQueue(pacer, Runnable::run);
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

    private int items(int request) {
        return sent.get(request).getAsJsonArray("items").size();
    }

    @Test
    void aPlacedRareBlockGoesWithItsPlacePlainAsItIs() {
        SeenItem egg = new SeenItem("DRAGON_EGG", "", List.of(), Map.of());
        MapPlace pedestal = new MapPlace(0, 66, 0, "the_end");
        queue.seen(egg, pedestal);
        queue.seen(egg, new MapPlace(2, 66, 1, "the_end"));
        assertEquals(List.of(new CollectableQueue.Entry(egg, pedestal)), queue.waitingEntries());

        queue.tick(0, this::send);
        Contracts.assertValid("collectables-report", sent.getFirst());
        assertTrue(queue.waitingEntries().isEmpty());
    }

    @Test
    void sendsEachItemOnceAndAHungOneAgainOnlyFarFromWhereItWasSeen() {
        queue.seen(POOP, null);
        queue.seen(POOP, null);
        queue.seen(POOP, WALL);
        queue.seen(POOP, new MapPlace(818, 72, -1200, "overworld"));
        queue.seen(POOP, new MapPlace(812, 70, -1204, "the_nether"));
        queue.seen(new SeenItem("DIRT", "Just dirt", List.of(), Map.of()), null);
        assertEquals(3, queue.waiting());
        queue.tick(0, null);
        assertTrue(sent.isEmpty());

        queue.tick(0, this::send);
        Contracts.assertValid("collectables-report", sent.getFirst());
        assertEquals(3, items(0));
        assertEquals(
                "overworld",
                sent.getFirst()
                        .getAsJsonArray("items")
                        .get(1)
                        .getAsJsonObject()
                        .getAsJsonObject("seen")
                        .get("world")
                        .getAsString());
        assertEquals(0, queue.waiting());
    }

    @Test
    void sendsTenAtATimeAtMostOnceAMinute() {
        for (int index = 0; index < 12; index++) {
            queue.seen(POOP, new MapPlace(index * 100, 64, 0, "overworld"));
        }
        queue.tick(0, this::send);
        queue.tick(CollectableQueue.EVERY_MS - 1, this::send);
        assertEquals(1, sent.size());
        assertEquals(CollectableQueue.MAX_PER_REQUEST, items(0));
        queue.tick(CollectableQueue.EVERY_MS, this::send);
        assertEquals(2, items(1));
    }

    @Test
    void aRequestHoldsFewerItemsWhenTheirLoreIsLong() {
        List<String> lore = java.util.Collections.nCopies(SeenItem.MAX_LORE_LINES, "§5" + "€".repeat(254));
        for (int index = 0; index < 5; index++) {
            queue.seen(new SeenItem("PAPER", "Note " + index, lore, Map.of()), null);
        }
        queue.tick(0, this::send);
        Contracts.assertValid("collectables-report", sent.getFirst());
        assertEquals(3, items(0));
        assertTrue(sent.getFirst().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                <= CollectableQueue.MAX_BYTES);
        assertEquals(2, queue.waiting());
    }

    @Test
    void keepsThemAfterAFailureOrA429AndDropsARefusal() {
        answers.add(CompletableFuture.failedFuture(new IOException("unreachable")));
        queue.seen(POOP, null);
        queue.tick(0, this::send);
        assertEquals(1, queue.waiting());

        refuse(429);
        queue.tick(CollectableQueue.EVERY_MS, this::send);
        assertEquals(1, queue.waiting());
        assertFalse(pacer.ready(CollectableQueue.EVERY_MS + RequestPacer.GAP_MS));

        refuse(400);
        queue.tick(CollectableQueue.EVERY_MS + RequestPacer.TOO_MANY_WAIT_MS, this::send);
        assertEquals(0, queue.waiting());
        assertEquals(3, sent.size());
        // Dropped for the session: seeing it again isn't news
        queue.seen(POOP, null);
        assertEquals(0, queue.waiting());
    }

    @Test
    void anAccountThatMayNotSendStopsItForTheSession() {
        refuse(403);
        queue.seen(POOP, null);
        queue.seen(TICKET, null);
        queue.tick(0, this::send);
        assertTrue(queue.isStopped());
        queue.seen(TICKET, WALL);
        assertEquals(0, queue.waiting());
    }

    @Test
    void keepsTheNewestWhenTooManyWait() {
        for (int index = 0; index <= CollectableQueue.MAX_WAITING; index++) {
            queue.seen(POOP, new MapPlace(index * 100, 64, 0, "overworld"));
        }
        assertEquals(CollectableQueue.MAX_WAITING, queue.waiting());
        queue.tick(0, this::send);
        assertEquals(
                100,
                sent.getFirst()
                        .getAsJsonArray("items")
                        .get(0)
                        .getAsJsonObject()
                        .getAsJsonObject("seen")
                        .get("x")
                        .getAsInt());
    }

    @Test
    void statusReportsSentWaitingAndEta() {
        assertEquals("Collectables: none seen this session.", queue.status(true, 0));
        assertTrue(queue.status(false, 0).contains("not paired"));

        for (int index = 0; index < 12; index++) {
            queue.seen(POOP, new MapPlace(index * 100, 64, 0, "overworld"));
        }
        assertTrue(queue.status(false, 0).contains("12 queued"));
        assertEquals("Collectables: 0 sent, 12 waiting (about 5 s left).", queue.status(true, 0));

        CompletableFuture<Boolean> pending = new CompletableFuture<>();
        answers.add(pending);
        queue.tick(0, this::send);
        assertEquals(0, queue.sent());
        assertEquals("Collectables: 0 sent, 12 waiting (about 5 s left).", queue.status(true, 0));

        pending.complete(true);
        assertEquals(10, queue.sent());
        assertEquals("Collectables: 10 sent, 2 waiting (about 3 s left).", queue.status(true, 2_000));

        queue.tick(CollectableQueue.EVERY_MS, this::send);
        assertEquals(12, queue.sent());
        assertEquals(
                "Collectables: 12 sent this session, none waiting.", queue.status(true, CollectableQueue.EVERY_MS));
    }

    @Test
    void statusReportsSendingNowAndStopped() {
        CompletableFuture<Boolean> pending = new CompletableFuture<>();
        answers.add(pending);
        queue.seen(POOP, null);
        queue.tick(0, this::send);
        assertEquals("Collectables: 0 sent, 1 waiting (sending now).", queue.status(true, 0));

        pending.completeExceptionally(new SyncApi.SyncApiException(403, "refused", List.of()));
        assertTrue(queue.status(true, 0).contains("stopped this session"));
    }
}
