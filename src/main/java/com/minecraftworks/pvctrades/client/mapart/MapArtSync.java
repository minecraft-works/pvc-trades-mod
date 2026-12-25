package com.minecraftworks.pvctrades.client.mapart;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.collect.CollectableQueue;
import com.minecraftworks.pvctrades.collect.SeenItem;
import com.minecraftworks.pvctrades.mapart.MapArtBundleQueue;
import com.minecraftworks.pvctrades.mapart.MapArtBundleReport;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtColors;
import com.minecraftworks.pvctrades.mapart.MapArtIndex;
import com.minecraftworks.pvctrades.mapart.MapArtIndexFetcher;
import com.minecraftworks.pvctrades.mapart.MapArtSendQueue;
import com.minecraftworks.pvctrades.mapart.MapPlace;
import com.minecraftworks.pvctrades.mapart.PlaceQueue;
import com.minecraftworks.pvctrades.mapart.RequestPacer;
import com.minecraftworks.pvctrades.mapart.SendProgress;
import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Map art and the website, for {@link MapArtController}: sends what was collected ({@link MapArtSendQueue}), a listed
 * shop's bundles ({@link MapArtBundleQueue}), the frame places and the server's items seen ({@link CollectableQueue}), all
 * paced by one {@link RequestPacer}; fetches the
 * website's index and settles what it shows; follows sending for the list's header. Only on the trade server with a
 * paired game. Used on the client thread; network answers are handed to it.
 */
final class MapArtSync {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** The website's index is edge-cached this long: asking more often gains nothing. */
    static final long INDEX_REFRESH_MS = 5 * 60 * 1000;
    /** Frame places go to the website at most this often. */
    static final long PLACES_EVERY_MS = 60 * 1000;
    /** What to send is looked for at least this often, for the larger pictures that have stood long enough. */
    static final long FILL_EVERY_MS = 10_000;

    private static final int BAD_REQUEST = 400;
    private static final int TOO_MANY = 429;

    private final ModConfig config;
    private final SyncController sync;
    private final Consumer<String> say;
    private final String userAgent;
    private final LongSupplier clock;
    private final Executor clientThread;

    private final RequestPacer pacer = new RequestPacer();
    private MapArtBundleQueue bundles;
    private CollectableQueue collectables;
    private @Nullable MapArtSendQueue queue;
    private @Nullable SyncApi syncApi;
    private @Nullable String syncApiUrl;
    private long lastPlacesSent = Long.MIN_VALUE;
    private boolean sendingPlaces;

    /** The website's index, once fetched. */
    private @Nullable MapArtIndex index;
    /** When the index was last read (a 304 too): what was sent before shows by then, unless removed there. */
    private long indexReadAt;

    private @Nullable MapArtIndexFetcher fetcher;
    private @Nullable String fetcherUrl;
    private boolean fetching;
    /** Whether the website's index was asked for once (fetched or not): only then is anything sent. */
    private boolean indexTried;

    private long lastIndexFetch = Long.MIN_VALUE;
    private long markedRevision = -1;
    private long filledRevision = -1;
    private long filledAt = Long.MIN_VALUE;
    private SendProgress progress = new SendProgress();
    /** What the list's header shows of sending: replaced only when it changes, so its text is made only then. */
    private SendProgress.View view = SendProgress.View.IDLE;

    private boolean stopTold;
    private boolean unpairedTold;

    /**
     * @param say shows a line in the chat
     * @param clientThread runs the network answers' handling
     */
    MapArtSync(
            ModConfig config,
            SyncController sync,
            Consumer<String> say,
            String userAgent,
            LongSupplier clock,
            Executor clientThread) {
        this.config = config;
        this.sync = sync;
        this.say = say;
        this.userAgent = userAgent;
        this.clock = clock;
        this.clientThread = clientThread;
        this.bundles = new MapArtBundleQueue(pacer, clientThread);
        this.collectables = new CollectableQueue(pacer, clientThread);
    }

    /** Another server's cache is ready: what it holds is sent from now on. */
    void opened(MapArtCache cache, MapArtColors colors) {
        markedRevision = -1;
        filledRevision = -1;
        queue = new MapArtSendQueue(cache, colors, pacer, clientThread, outcome -> progress.answered());
    }

    /** The player left the server. */
    void left() {
        queue = null;
        bundles = new MapArtBundleQueue(pacer, clientThread);
        collectables = new CollectableQueue(pacer, clientThread);
        progress = new SendProgress();
        view = SendProgress.View.IDLE;
        stopTold = false;
        unpairedTold = false;
    }

    /** Every tick on the trade server: the next request, a shop's bundles before the pictures. */
    void tick(long now) {
        // Before the pictures: a shop's bundles are one request, which a long queue of pictures would hold back
        bundles.tick(now, bundlesApi());
        collectables.tick(now, collectablesApi());
        MapArtSendQueue sending = queue;
        if (sending != null) {
            MapArtSendQueue.Api api = api();
            sending.tick(now, api);
            followProgress(sending, api == null, now);
        }
    }

    /**
     * The player saw one of the server's items, for the website's Collectables page.
     *
     * @param place the item frame or display it hangs in; {@code null} for one carried, kept or offered
     */
    void itemSeen(SeenItem item, @Nullable MapPlace place) {
        collectables.seen(item, place);
    }

    /** The server's items waiting to be sent to the Collectables page. */
    List<CollectableQueue.Entry> collectablesWaiting() {
        return collectables.waitingEntries();
    }

    /** A listed shop's trade window offered bundles of maps. */
    void bundlesOffered(MapArtBundleReport report, long now) {
        bundles.offered(report, now);
    }

    /**
     * After a look at the maps around: fetches the index when due, settles what it shows, queues what is to be sent,
     * says when sending stopped, and reports frame places.
     *
     * @param foundSome whether the look found pictures or larger pictures new to the cache
     */
    void looked(MapArtCache cache, boolean foundSome, long now) {
        fetchIndex(now);
        // Only with a fetched index: the empty one before it would show nothing on the website
        MapArtIndex known = index;
        if (known != null && cache.sendRevision() != markedRevision) {
            cache.markOnSite(known, indexReadAt, now);
            markedRevision = cache.sendRevision();
        }
        MapArtSendQueue sending = queue;
        if (sending != null
                && indexTried
                && canSend()
                && (cache.sendRevision() != filledRevision || now - filledAt >= FILL_EVERY_MS)) {
            sending.fill(now);
            filledRevision = cache.sendRevision();
            filledAt = now;
        }
        if (sending != null) {
            tellStopped(sending, foundSome);
        }
        reportPlaces(cache, now);
    }

    /**
     * Sends the frame places of sent pictures and pieces seen far from where they were reported
     * ({@code POST /map-art/seen}): at most once a minute, a request at a time, only on the trade server with a paired
     * game. Kept for the next try after a failure or 429; dropped when the Worker refuses them (400).
     */
    private void reportPlaces(MapArtCache cache, long now) {
        String token = config.pairedToken();
        if (sendingPlaces
                || token == null
                || !sync.isActive()
                || !pacer.ready(now)
                || (lastPlacesSent != Long.MIN_VALUE && now - lastPlacesSent < PLACES_EVERY_MS)) {
            return;
        }
        List<PlaceQueue.Entry> batch = cache.placesDue();
        if (batch.isEmpty()) {
            return;
        }
        lastPlacesSent = now;
        sendingPlaces = true;
        pacer.used(now);
        CompletableFuture<?> unused = syncApi()
                .reportMapArtSeen(token, PlaceQueue.toJson(batch))
                .whenCompleteAsync(
                        (published, error) -> {
                            sendingPlaces = false;
                            if (error == null) {
                                cache.placesReported(batch, clock.getAsLong());
                            } else if (SyncApi.cause(error) instanceof SyncApi.SyncApiException refused
                                    && refused.status() == BAD_REQUEST) {
                                LOG.warn(
                                        "The sync server refused {} map art places: {}",
                                        batch.size(),
                                        refused.getMessage());
                                cache.placesDropped(batch);
                            } else {
                                if (SyncApi.cause(error) instanceof SyncApi.SyncApiException refused
                                        && refused.status() == TOO_MANY) {
                                    pacer.tooMany(clock.getAsLong());
                                }
                                LOG.debug("Map art places not sent, kept for later: {}", error.toString());
                            }
                        },
                        clientThread);
    }

    /** Follows the send queue for the list's header. */
    private void followProgress(MapArtSendQueue sending, boolean paused, long now) {
        int waiting = sending.waiting();
        progress.update(waiting);
        SendProgress.View next = progress.view(waiting, pacer.next(), paused, now);
        if (!next.equals(view)) {
            view = next;
        }
    }

    /** See {@link MapArtController#progress}. */
    SendProgress.View progress() {
        return view;
    }

    /** Says once a session when map art found can't be sent for good: the account may not, or the game isn't paired. */
    private void tellStopped(MapArtSendQueue sending, boolean foundSome) {
        if (!stopTold && sending.isStopped()) {
            stopTold = true;
            say.accept("Map art is no longer sent this session: this account may not add it. It stays saved here.");
        } else if (!unpairedTold && foundSome && config.pairedToken() == null) {
            unpairedTold = true;
            say.accept("Map art is saved here but not sent: pair this game (/pvctrades pair <code>) to add it to"
                    + " PVC Trades.");
        }
    }

    /** Whether map art can be sent: on the trade server with a paired game. */
    boolean canSend() {
        return sync.isActive() && config.pairedToken() != null;
    }

    /** See {@link MapArtController#isQueued}. */
    boolean isQueued(String id) {
        MapArtSendQueue current = queue;
        return current != null && current.isQueued(id);
    }

    /** See {@link MapArtController#failure}. */
    @Nullable String failure(String id) {
        MapArtSendQueue current = queue;
        return current == null ? null : current.failure(id);
    }

    /** See {@link MapArtController#notSending}. */
    @Nullable String notSending() {
        MapArtSendQueue current = queue;
        if (current != null && current.isStopped()) {
            return "This account may not add map art.";
        }
        return canSend() ? null : "Pair this game (/pvctrades pair) to send them to the website.";
    }

    /** The Worker's map art requests with this game's token; {@code null} while it can't send. */
    private MapArtSendQueue.@Nullable Api api() {
        String token = config.pairedToken();
        if (token == null || !sync.isActive()) {
            return null;
        }
        return new MapArtSendQueue.Api() {
            @Override
            public CompletableFuture<Boolean> picture(JsonObject body) {
                return syncApi().reportMapArt(token, body);
            }

            @Override
            public CompletableFuture<Boolean> piece(JsonObject body) {
                return syncApi().reportMapArtPiece(token, body);
            }
        };
    }

    /** {@code POST /map-art/bundles} with this game's token; {@code null} while it can't send. */
    private @Nullable Function<JsonObject, CompletableFuture<Boolean>> bundlesApi() {
        String token = config.pairedToken();
        if (token == null || !sync.isActive()) {
            return null;
        }
        return body -> syncApi().reportMapArtBundles(token, body);
    }

    /** {@code POST /collectables} with this game's token; {@code null} while it can't send. */
    private @Nullable Function<JsonObject, CompletableFuture<Boolean>> collectablesApi() {
        String token = config.pairedToken();
        if (token == null || !sync.isActive()) {
            return null;
        }
        return body -> syncApi().reportCollectables(token, body);
    }

    private SyncApi syncApi() {
        SyncApi current = syncApi;
        if (current == null || !config.syncUrl.equals(syncApiUrl)) {
            current = new SyncApi(URI.create(config.syncUrl), userAgent);
            syncApi = current;
            syncApiUrl = config.syncUrl;
        }
        return current;
    }

    private void fetchIndex(long now) {
        if (fetching || (lastIndexFetch != Long.MIN_VALUE && now - lastIndexFetch < INDEX_REFRESH_MS)) {
            return;
        }
        lastIndexFetch = now;
        fetching = true;
        MapArtIndexFetcher current = fetcher;
        if (current == null || !config.historyUrl.equals(fetcherUrl)) {
            current = new MapArtIndexFetcher(URI.create(config.historyUrl), userAgent);
            fetcher = current;
            fetcherUrl = config.historyUrl;
        }
        CompletableFuture<?> unused = current.fetch()
                .whenCompleteAsync(
                        (fetched, error) -> {
                            fetching = false;
                            indexTried = true;
                            if (error != null) {
                                LOG.debug("Map art index not fetched: {}", error.toString());
                            } else if (fetched != null) {
                                indexReadAt = clock.getAsLong();
                                // Unchanged (304) or not, it is newer: the pieces sent are looked at again
                                markedRevision = -1;
                                fetched.ifPresent(this::accept);
                            }
                        },
                        clientThread);
    }

    /** The website's index, {@code null} before it was fetched. */
    @Nullable MapArtIndex index() {
        return index;
    }

    /** Uses the website's index (from the Worker, or the game test). */
    void accept(MapArtIndex fetched) {
        index = fetched;
        markedRevision = -1;
    }
}
