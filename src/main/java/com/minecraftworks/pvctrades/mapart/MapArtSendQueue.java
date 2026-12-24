package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Sends the collected map art to the website by itself, one request at a time, paced by a {@link RequestPacer}:
 * every picture with something to send ({@code POST /map-art}, with the link it has), and every larger picture once
 * it has stood {@link #SETTLE_MS} (its maps first, then {@code POST /map-art/piece}; a 409 sends the maps it names
 * and tries the piece once more). A 429 waits a minute and goes on; a network or server error is tried
 * {@link #TRIES} times, {@link #RETRY_MS} apart; another refusal fails that one for the session, and a 401 or 403
 * (an account that may not send) stops sending for the session. A picture's colours not in memory are read first
 * ({@link MapArtColors}), off the client thread: the queue waits for them. Used on one thread: {@link #tick} drives
 * it.
 */
public final class MapArtSendQueue {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Tries of a picture or piece before it fails, when the network or the server fails. */
    public static final int TRIES = 3;
    /** Wait before trying again after a network error or a server error. */
    public static final long RETRY_MS = 15_000;
    /** A larger picture is sent once found this long ago: a wall seen bit by bit is whole by then. */
    public static final long SETTLE_MS = 30_000;
    /** A picture the server couldn't be reached for is tried again after this long. */
    public static final long FAILED_RETRY_MS = 5 * 60_000;
    /** A picture the server refused is tried again after this long (it may take it after an update). */
    public static final long REFUSED_RETRY_MS = 60 * 60_000;
    /** A larger picture whose maps the server keeps missing (409) waits this long after so many tries. */
    static final int CONFLICT_TRIES = 3;

    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final int CONFLICT = 409;
    private static final int TOO_MANY = 429;
    private static final int SERVER_ERROR = 500;

    /** The sync Worker's map art requests. */
    public interface Api {
        /**
         * {@code POST /map-art}.
         *
         * @return published (204) or waiting for review (202); fails with a {@link SyncApi.SyncApiException} when
         *     refused
         */
        CompletableFuture<Boolean> picture(JsonObject body);

        /** {@code POST /map-art/piece}; as {@link #picture}, and a 409 lists the missing maps. */
        CompletableFuture<Boolean> piece(JsonObject body);
    }

    /** How a request went. */
    public enum Outcome {
        /** Published (204). */
        PUBLISHED,
        /** Waits for review (202): the site owner doesn't trust the account yet. */
        PENDING,
        /** Refused, or the server not reached. */
        FAILED
    }

    /**
     * A picture (by hash) or a larger picture (by key) to send.
     *
     * @param again a picture a larger picture's 409 named: sent even when it was sent before
     */
    private record Job(boolean piece, String id, boolean again) {}

    /** Why a picture or piece wasn't sent, and when it may be tried again. */
    private record Failure(String reason, long retryAt) {}

    private final MapArtCache cache;
    private final MapArtColors colors;
    private final RequestPacer pacer;
    private final Executor executor;
    private final Consumer<Outcome> told;
    private final Deque<Job> jobs = new ArrayDeque<>();
    /** The ids of the jobs waiting and the one on its way. */
    private final Set<String> queued = new HashSet<>();

    private final Map<String, Integer> tries = new HashMap<>();
    private final Map<String, Failure> failures = new HashMap<>();
    /** Larger pictures held back without failing (the server kept missing their maps), until then. */
    private final Map<String, Long> held = new HashMap<>();

    private final Map<String, Integer> conflicts = new HashMap<>();
    private @Nullable Job inFlight;
    /** The picture whose colours are being read for its request, and them once read. */
    private @Nullable String reading;

    private byte @Nullable [] readColors;
    private boolean readDone;
    private long notBefore = Long.MIN_VALUE;
    private boolean stopped;
    /** The cache's {@link MapArtCache#sendRevision} at the last fill: -1 before the first. */
    private long filledRevision = -1;
    /** When the next fill may find something with the cache unchanged. */
    private long refillAt = Long.MIN_VALUE;

    /**
     * @param colors the pictures' colours
     * @param executor runs the answers' handling (the client thread)
     * @param told how each request went
     */
    public MapArtSendQueue(
            MapArtCache cache, MapArtColors colors, RequestPacer pacer, Executor executor, Consumer<Outcome> told) {
        this.cache = cache;
        this.colors = colors;
        this.pacer = pacer;
        this.executor = executor;
        this.told = told;
    }

    /**
     * Queues what has something to send and isn't queued (a failure only once its retry time came): pictures newest
     * first, then the larger pictures found at least {@link #SETTLE_MS} ago that are no part of a bigger one and all
     * of whose maps the website has (sent or on the site). Notes when it is worth looking again without a change of
     * the cache ({@link #fillIfDue}).
     */
    public void fill(long now) {
        if (stopped) {
            return;
        }
        filledRevision = cache.sendRevision();
        // What time alone can make ready: a piece settling, a held piece or a failure coming due
        refillAt = Long.MAX_VALUE;
        for (Picture picture : cache.pictures()) {
            if (picture.needsSending()) {
                queue(new Job(false, picture.hash(), false), false, now);
            }
        }
        for (Piece piece : cache.pieces()) {
            if (piece.needsSending() && isReady(piece, now)) {
                queue(new Job(true, piece.key(), false), false, now);
            }
        }
        for (Failure failure : failures.values()) {
            if (failure.retryAt() > now) {
                refillAt = Math.min(refillAt, failure.retryAt());
            }
        }
    }

    /**
     * {@link #fill} when something that decides what to queue changed since the last fill (a picture, link or larger
     * picture of the cache: {@link MapArtCache#sendRevision}), or when a time it waited for came (a larger picture's
     * settling, a held one, a failure's retry); else nothing, and at no cost.
     *
     * @return whether it looked
     */
    public boolean fillIfDue(long now) {
        if (stopped || (cache.sendRevision() == filledRevision && now < refillAt)) {
            return false;
        }
        fill(now);
        return true;
    }

    /** Whether a larger picture not sent has settled, isn't held, has all its maps sent and is no part of another. */
    private boolean isReady(Piece piece, long now) {
        long settledAt = piece.firstSeen() + SETTLE_MS;
        if (now < settledAt) {
            refillAt = Math.min(refillAt, settledAt);
            return false;
        }
        long heldUntil = held.getOrDefault(piece.key(), Long.MIN_VALUE);
        if (now < heldUntil) {
            refillAt = Math.min(refillAt, heldUntil);
            return false;
        }
        return mapsSent(piece) && !cache.isSubPiece(piece);
    }

    /** Whether every map of a larger picture was sent (or the website shows it). */
    private boolean mapsSent(Piece piece) {
        for (String hash : piece.hashes()) {
            Picture map = cache.picture(hash);
            if (map == null || !map.isSent()) {
                return false;
            }
        }
        return true;
    }

    private void queue(Job job, boolean first, long now) {
        Failure failure = failures.get(job.id());
        if (failure != null && now < failure.retryAt()) {
            return;
        }
        if (!queued.add(job.id())) {
            return;
        }
        failures.remove(job.id());
        if (first) {
            jobs.addFirst(job);
        } else {
            jobs.add(job);
        }
    }

    /** How many wait to be sent, the one on its way included. */
    public int waiting() {
        return queued.size();
    }

    /** Whether a picture's hash or a piece's key waits or is being sent. */
    public boolean isQueued(String id) {
        return queued.contains(id);
    }

    /** Why a picture or piece could not be sent (it is tried again later), {@code null} when it didn't fail. */
    public @Nullable String failure(String id) {
        Failure failure = failures.get(id);
        return failure == null ? null : failure.reason();
    }

    /** Whether the account may not send map art: nothing is sent this session. */
    public boolean isStopped() {
        return stopped;
    }

    /**
     * Sends the next request when the pacer and the retry wait allow, one at a time.
     *
     * @param api the Worker, {@code null} while the game can't send (not paired, or not on the trade server)
     */
    public void tick(long now, @Nullable Api api) {
        if (api == null) {
            return;
        }
        // Jobs with nothing to send go at once; the first that sends a request ends the look
        for (Job job = jobs.peek(); job != null && isFree(now); job = jobs.peek()) {
            if (job.piece()) {
                sendPiece(job, now, api);
            } else {
                sendPicture(job, now, api);
            }
        }
    }

    /** No request or read on its way, and the pace and the retry wait allow the next. */
    private boolean isFree(long now) {
        return !stopped && inFlight == null && (reading == null || readDone) && pacer.ready(now) && now >= notBefore;
    }

    private void sendPicture(Job job, long now, Api api) {
        Picture picture = cache.picture(job.id());
        if (picture == null || !(picture.needsSending() || job.again())) {
            // Sent another way meanwhile: nothing to send
            done(job);
            return;
        }
        byte[] found = colors.now(job.id());
        if (found == null) {
            if (!job.id().equals(reading)) {
                read(job.id());
            }
            if (!readDone) {
                // Read off this thread: sent at a tick once it came
                return;
            }
            found = readColors;
            reading = null;
            readColors = null;
        }
        if (found == null) {
            fail(job, "Its picture is no longer on disk.", now + REFUSED_RETRY_MS);
            return;
        }
        Link link = picture.link();
        MapArtReport report = MapArtReport.of(picture, link, found);
        request(job, now, api.picture(report.toJson()), published -> {
            cache.sent(job.id(), link, report.seen(), published, now);
        });
    }

    /** Reads a picture's colours for its request; one read after another came back is a new one. */
    private void read(String hash) {
        reading = hash;
        readColors = null;
        readDone = false;
        colors.get(hash, found -> {
            if (hash.equals(reading)) {
                readColors = found;
                readDone = true;
            }
        });
    }

    private void sendPiece(Job job, long now, Api api) {
        Piece piece = cache.piece(job.id());
        if (piece == null || !piece.needsSending() || cache.isSubPiece(piece)) {
            // Gone, sent another way, or a part of a bigger one found since it was queued
            done(job);
            return;
        }
        if (!mapsSent(piece)) {
            // A map isn't sent (yet): it goes first, and the piece is queued again once all are
            done(job);
            piece.hashes().stream()
                    .filter(hash -> {
                        Picture map = cache.picture(hash);
                        return map != null && !map.isSent();
                    })
                    .toList()
                    .reversed()
                    .forEach(hash -> queue(new Job(false, hash, false), true, now));
            return;
        }
        MapArtPieceReport report = MapArtPieceReport.of(piece);
        request(job, now, api.piece(report.toJson()), published -> {
            cache.pieceSent(job.id(), report.seen(), published, now);
        });
    }

    /** Sends one request and handles its answer on the executor. */
    private void request(Job job, long now, CompletableFuture<Boolean> answer, Consumer<Boolean> took) {
        inFlight = job;
        pacer.used(now);
        CompletableFuture<?> _ = answer.whenCompleteAsync(
                (published, error) -> {
                    inFlight = null;
                    if (error == null) {
                        boolean live = Boolean.TRUE.equals(published);
                        took.accept(live);
                        done(job);
                        conflicts.remove(job.id());
                        told.accept(live ? Outcome.PUBLISHED : Outcome.PENDING);
                    } else {
                        refused(job, now, error);
                    }
                },
                executor);
    }

    private void refused(Job job, long now, Throwable error) {
        Throwable cause = SyncApi.cause(error);
        if (cause instanceof SyncApi.SyncApiException refusal) {
            int status = refusal.status();
            if (status == TOO_MANY) {
                pacer.tooMany(now);
                return;
            }
            if (status == UNAUTHORIZED || status == FORBIDDEN) {
                LOG.info("Map art is not sent this session: {}", refusal.getMessage());
                stopped = true;
                jobs.clear();
                queued.clear();
                return;
            }
            if (status == CONFLICT && job.piece()) {
                conflict(job, refusal.missing(), now);
                return;
            }
            if (status < SERVER_ERROR) {
                LOG.warn("The sync server refused map art {}: {}", job.id(), refusal.getMessage());
                fail(job, "Refused by the server (" + refusal.getMessage() + ").", now + REFUSED_RETRY_MS);
                return;
            }
        }
        int tried = tries.merge(job.id(), 1, Integer::sum);
        LOG.debug("Map art {} not sent (try {}): {}", job.id(), tried, cause.toString());
        if (tried >= TRIES) {
            fail(job, "Could not reach the sync server; tried again later.", now + FAILED_RETRY_MS);
            return;
        }
        notBefore = now + RETRY_MS;
    }

    /**
     * The server lacks maps of a larger picture (409): they go again, in front of it, and it is tried after them; never
     * a failure. After {@link #CONFLICT_TRIES} rounds it waits a while instead of asking again at once.
     */
    private void conflict(Job job, List<String> missing, long now) {
        int round = conflicts.merge(job.id(), 1, Integer::sum);
        if (round > CONFLICT_TRIES) {
            done(job);
            conflicts.remove(job.id());
            held.put(job.id(), now + FAILED_RETRY_MS);
            refillAt = Math.min(refillAt, now + FAILED_RETRY_MS);
            LOG.debug("Map art piece {} waits: the server keeps missing its maps {}", job.id(), missing);
            return;
        }
        missing.stream()
                .filter(hash -> cache.picture(hash) != null)
                .toList()
                .reversed()
                .forEach(hash -> {
                    jobs.removeIf(waiting -> !waiting.piece() && waiting.id().equals(hash));
                    queued.remove(hash);
                    queue(new Job(false, hash, true), true, now);
                });
    }

    private void fail(Job job, String reason, long retryAt) {
        done(job);
        failures.put(job.id(), new Failure(reason, retryAt));
        refillAt = Math.min(refillAt, retryAt);
        told.accept(Outcome.FAILED);
    }

    private void done(Job job) {
        jobs.remove(job);
        queued.remove(job.id());
        tries.remove(job.id());
    }
}
