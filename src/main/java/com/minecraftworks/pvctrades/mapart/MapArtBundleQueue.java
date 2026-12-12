package com.minecraftworks.pvctrades.mapart;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Function;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Sends the bundles of map art the listed shops' trade windows offer ({@code POST /map-art/bundles}): a shop's list
 * once a session, and again only when it changes; one request at a time, paced by the {@link RequestPacer} of every
 * map art request. A 429 waits for the pacer, a network or server error is tried again after {@link #RETRY_MS},
 * another refusal drops that list, and a 401 or 403 (an account that may not send) stops it for the session. Used on
 * one thread: {@link #tick} drives it.
 */
public final class MapArtBundleQueue {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Wait before trying a list again after a network or server error. */
    public static final long RETRY_MS = 60_000;

    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final int TOO_MANY = 429;
    private static final int SERVER_ERROR = 500;

    /** A list to send, not before then. */
    private record Waiting(MapArtBundleReport report, long notBefore) {}

    private final RequestPacer pacer;
    private final Executor executor;
    /** Per shop, the list the Worker answered this session (taken, or refused for good). */
    private final Map<String, MapArtBundleReport> answered = new HashMap<>();
    /** Per shop, the list to send, in the order they came. */
    private final Map<String, Waiting> waiting = new LinkedHashMap<>();

    private @Nullable MapArtBundleReport inFlight;
    private boolean stopped;

    /** @param executor runs the answers' handling (the client thread) */
    public MapArtBundleQueue(RequestPacer pacer, Executor executor) {
        this.pacer = pacer;
        this.executor = executor;
    }

    /**
     * A listed shop's trade window offered these bundles: queued unless the Worker has this list from this session, or
     * it is on its way. A list queued earlier for the shop is replaced.
     */
    public void offered(MapArtBundleReport report, long now) {
        if (stopped || report.isEmpty() || report.equals(answered.get(report.shopKey())) || report.equals(inFlight)) {
            return;
        }
        waiting.put(report.shopKey(), new Waiting(report, now));
    }

    /**
     * Sends the next list when the pacer allows and none is on its way.
     *
     * @param send {@code POST /map-art/bundles} (published or pending; fails with a {@link SyncApi.SyncApiException}
     *     when refused), {@code null} while the game can't send
     */
    public void tick(long now, @Nullable Function<JsonObject, CompletableFuture<Boolean>> send) {
        if (send == null || stopped || inFlight != null || !pacer.ready(now)) {
            return;
        }
        for (Iterator<Waiting> it = waiting.values().iterator(); it.hasNext(); ) {
            Waiting next = it.next();
            if (now < next.notBefore()) {
                continue;
            }
            it.remove();
            MapArtBundleReport report = next.report();
            inFlight = report;
            pacer.used(now);
            CompletableFuture<?> unused = send.apply(report.toJson())
                    .whenCompleteAsync((published, error) -> answer(report, error, now), executor);
            return;
        }
    }

    /** How many lists wait to be sent, the one on its way included. */
    public int waiting() {
        return waiting.size() + (inFlight == null ? 0 : 1);
    }

    /** Whether the account may not send map art: nothing is sent this session. */
    public boolean isStopped() {
        return stopped;
    }

    private void answer(MapArtBundleReport report, @Nullable Throwable error, long now) {
        inFlight = null;
        if (error == null) {
            answered.put(report.shopKey(), report);
            return;
        }
        Throwable cause = SyncApi.cause(error);
        if (cause instanceof SyncApi.SyncApiException refusal) {
            int status = refusal.status();
            if (status == TOO_MANY) {
                pacer.tooMany(now);
                retry(report, now);
                return;
            }
            if (status == UNAUTHORIZED || status == FORBIDDEN) {
                LOG.info("Map art bundles are not sent this session: {}", refusal.getMessage());
                stopped = true;
                waiting.clear();
                return;
            }
            if (status < SERVER_ERROR) {
                LOG.warn(
                        "The sync server refused the map art bundles of {}: {}",
                        report.shopKey(),
                        refusal.getMessage());
                answered.put(report.shopKey(), report);
                return;
            }
        }
        LOG.debug("Map art bundles of {} not sent, tried again later: {}", report.shopKey(), cause.toString());
        retry(report, now + RETRY_MS);
    }

    /** Tries a list again then, unless a newer list of the shop came meanwhile. */
    private void retry(MapArtBundleReport report, long notBefore) {
        waiting.putIfAbsent(report.shopKey(), new Waiting(report, notBefore));
    }
}
