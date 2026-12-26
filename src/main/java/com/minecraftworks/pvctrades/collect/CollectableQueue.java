package com.minecraftworks.pvctrades.collect;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.mapart.MapPlace;
import com.minecraftworks.pvctrades.mapart.RequestPacer;
import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Sends the server's items the player sees to the website ({@code POST /collectables}): each item once a session, and
 * a hung one again where it hangs more than {@link MapPlace#NEAR_BLOCKS} from the places sent for it; at most
 * {@link #MAX_PER_REQUEST} at a time, a request at most every {@link #EVERY_MS}, paced by the {@link RequestPacer} of
 * every map art request. A network or server error or a 429 keeps them for the next try, another refusal drops them,
 * and a 401 or 403 (an account that may not send) stops it for the session. Used on one thread: {@link #tick} drives
 * it.
 */
public final class CollectableQueue {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");

    /** Most items in one request. */
    public static final int MAX_PER_REQUEST = 10;
    /** Largest body the Worker takes, in bytes: a request holds fewer items when theirs are longer. */
    public static final int MAX_BYTES = 49_152;
    /** A request at most this often (12 req/min, leaving headroom on the shared 24 req/min pacer for map art). */
    public static final long EVERY_MS = 5_000;
    /** Most items waiting; the oldest go first. */
    public static final int MAX_WAITING = 2_000;

    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final int TOO_MANY = 429;
    private static final int SERVER_ERROR = 500;
    private static final int BODY_BYTES = "{\"items\":[]}".length();

    /**
     * An item to send.
     *
     * @param place the item frame or display it hangs in; {@code null} for one carried, kept or offered
     */
    public record Entry(SeenItem item, @Nullable MapPlace place) {}

    private final RequestPacer pacer;
    private final Executor executor;
    /** The items queued or sent this session. */
    private final Set<SeenItem> known = new HashSet<>();
    /** Per item, the places queued or sent this session. */
    private final Map<SeenItem, List<MapPlace>> places = new HashMap<>();

    private final Deque<Entry> waiting = new ArrayDeque<>();
    private @Nullable List<Entry> inFlight;
    private int sentCount;
    private long lastSent = Long.MIN_VALUE;
    private boolean stopped;

    /** @param executor runs the answers' handling (the client thread) */
    public CollectableQueue(RequestPacer pacer, Executor executor) {
        this.pacer = pacer;
        this.executor = executor;
    }

    /**
     * The player saw an item: queued when it is the server's and new this session, or hangs somewhere new.
     *
     * @param place the item frame or display it hangs in; {@code null} for one carried, kept or offered
     */
    public void seen(SeenItem item, @Nullable MapPlace place) {
        if (stopped || !item.isServerItem()) {
            return;
        }
        if (place == null) {
            if (known.add(item)) {
                add(new Entry(item, null));
            }
            return;
        }
        List<MapPlace> sent = places.computeIfAbsent(item, _ -> new ArrayList<>());
        if (place.isNearAny(sent)) {
            return;
        }
        sent.add(place);
        known.add(item);
        add(new Entry(item, place));
    }

    /**
     * Sends the next items when it is time, the pacer allows and none are on their way.
     *
     * @param send {@code POST /collectables} (published or pending; fails with a {@link SyncApi.SyncApiException} when
     *     refused), {@code null} while the game can't send
     */
    public void tick(long now, @Nullable Function<JsonObject, CompletableFuture<Boolean>> send) {
        if (send == null
                || stopped
                || inFlight != null
                || waiting.isEmpty()
                || (lastSent != Long.MIN_VALUE && now - lastSent < EVERY_MS)
                || !pacer.ready(now)) {
            return;
        }
        List<Entry> batch = new ArrayList<>();
        // The body's braces and key, then each item and its comma
        int bytes = BODY_BYTES;
        while (batch.size() < MAX_PER_REQUEST && !waiting.isEmpty()) {
            Entry next = waiting.getFirst();
            bytes += next.item().toJson(next.place()).toString().getBytes(StandardCharsets.UTF_8).length + 1;
            if (!batch.isEmpty() && bytes > MAX_BYTES) {
                break;
            }
            batch.add(waiting.removeFirst());
        }
        inFlight = batch;
        lastSent = now;
        pacer.used(now);
        CompletableFuture<?> _ =
                send.apply(toJson(batch)).whenCompleteAsync((published, error) -> answer(batch, error, now), executor);
    }

    /** How many items wait to be sent, those on their way included. */
    public int waiting() {
        List<Entry> sending = inFlight;
        return waiting.size() + (sending == null ? 0 : sending.size());
    }

    /** The items waiting to be sent, those on their way included, oldest first. */
    public List<Entry> waitingEntries() {
        List<Entry> entries = new ArrayList<>();
        List<Entry> sending = inFlight;
        if (sending != null) {
            entries.addAll(sending);
        }
        entries.addAll(waiting);
        return List.copyOf(entries);
    }

    /** How many items have been accepted by the server this session. */
    public int sent() {
        return sentCount;
    }

    /** Whether the account may not send: nothing is sent this session. */
    public boolean isStopped() {
        return stopped;
    }

    /**
     * One-line status for {@code /pvctrades collectables}: how many items were sent, how many wait, and roughly how
     * long the remaining batches will take.
     *
     * @param paired whether the mod currently has a token to send with
     * @param now current time in ms
     */
    public String status(boolean paired, long now) {
        if (stopped) {
            return "Collectables: stopped this session (account not allowed to send).";
        }
        int queued = waiting();
        if (!paired) {
            return queued == 0
                    ? "Collectables: not paired (pair with /pvctrades pair to send)."
                    : "Collectables: " + queued + " queued (not paired — pair with /pvctrades pair to send).";
        }
        if (queued == 0) {
            return sentCount == 0
                    ? "Collectables: none seen this session."
                    : "Collectables: " + sentCount + " sent this session, none waiting.";
        }
        String timing = formatRemaining(now);
        return "Collectables: " + sentCount + " sent, " + queued + " waiting (" + timing + ").";
    }

    private String formatRemaining(long now) {
        if (inFlight != null && waiting.isEmpty()) {
            return "sending now";
        }
        int remaining = waiting.size();
        int batches = (remaining + MAX_PER_REQUEST - 1) / MAX_PER_REQUEST;
        long nextWait = lastSent == Long.MIN_VALUE ? 0 : Math.max(0, EVERY_MS - (now - lastSent));
        long totalMs = nextWait + (batches - 1L) * EVERY_MS;
        if (totalMs <= 0) {
            return "sending next";
        }
        long seconds = (totalMs + 999) / 1_000;
        if (seconds < 60) {
            return "about " + seconds + " s left";
        }
        long minutes = (seconds + 59) / 60;
        return "about " + minutes + " min left";
    }

    /** The body of {@code POST /collectables}: {@code { items: [{ type, name, lore, enchant, seen? }] }}. */
    public static JsonObject toJson(List<Entry> entries) {
        JsonArray items = new JsonArray();
        for (Entry entry : entries) {
            items.add(entry.item().toJson(entry.place()));
        }
        JsonObject body = new JsonObject();
        body.add("items", items);
        return body;
    }

    private void add(Entry entry) {
        waiting.addLast(entry);
        while (waiting.size() > MAX_WAITING) {
            Entry evicted = waiting.removeFirst();
            if (evicted.place() == null) {
                known.remove(evicted.item());
            }
        }
    }

    private void answer(List<Entry> batch, @Nullable Throwable error, long now) {
        inFlight = null;
        if (error == null) {
            sentCount += batch.size();
            return;
        }
        Throwable cause = SyncApi.cause(error);
        if (cause instanceof SyncApi.SyncApiException refusal) {
            int status = refusal.status();
            if (status == UNAUTHORIZED || status == FORBIDDEN) {
                LOG.info("Collectables are not sent this session: {}", refusal.getMessage());
                stopped = true;
                waiting.clear();
                return;
            }
            if (status == TOO_MANY) {
                pacer.tooMany(now);
            } else if (status < SERVER_ERROR) {
                LOG.warn("The sync server refused {} collectables: {}", batch.size(), refusal.getMessage());
                return;
            }
        }
        LOG.debug("Collectables not sent, kept for later: {}", cause.toString());
        for (Entry entry : batch.reversed()) {
            waiting.addFirst(entry);
        }
    }
}
