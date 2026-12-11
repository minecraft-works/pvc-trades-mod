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
 * (an account that may not send) stops sending for the session. Used on one thread: {@link #tick} drives it.
 */
public final class MapArtSendQueue {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Tries of a picture or piece before it fails, when the network or the server fails. */
    public static final int TRIES = 3;
    /** Wait before trying again after a network error or a server error. */
    public static final long RETRY_MS = 15_000;
    /** A larger picture is sent once found this long ago: a wall seen bit by bit is whole by then. */
    public static final long SETTLE_MS = 30_000;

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

    private final MapArtCache cache;
    private final RequestPacer pacer;
    private final Executor executor;
    private final Consumer<Outcome> told;
    private final Deque<Job> jobs = new ArrayDeque<>();
    /** The ids of the jobs waiting and the one on its way. */
    private final Set<String> queued = new HashSet<>();

    private final Map<String, Integer> tries = new HashMap<>();
    private final Map<String, String> failures = new HashMap<>();
    private final Set<String> retriedPieces = new HashSet<>();
    private @Nullable Job inFlight;
    private long notBefore = Long.MIN_VALUE;
    private boolean stopped;

    /**
     * @param executor runs the answers' handling (the client thread)
     * @param told how each request went
     */
    public MapArtSendQueue(MapArtCache cache, RequestPacer pacer, Executor executor, Consumer<Outcome> told) {
        this.cache = cache;
        this.pacer = pacer;
        this.executor = executor;
        this.told = told;
    }

    /**
     * Queues what has something to send and isn't queued or failed: pictures newest first, then the larger pictures
     * found at least {@link #SETTLE_MS} ago that are no part of a bigger one.
     */
    public void fill(long now) {
        if (stopped) {
            return;
        }
        for (Picture picture : cache.pictures()) {
            if (picture.needsSending()) {
                queue(new Job(false, picture.hash(), false), false);
            }
        }
        for (Piece piece : cache.pieces()) {
            if (piece.needsSending()
                    && now - piece.firstSeen() >= SETTLE_MS
                    && !queued.contains(piece.key())
                    && !failures.containsKey(piece.key())
                    && !cache.isSubPiece(piece)) {
                queue(new Job(true, piece.key(), false), false);
            }
        }
    }

    private void queue(Job job, boolean first) {
        if (failures.containsKey(job.id()) || !queued.add(job.id())) {
            return;
        }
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

    /** Why a picture or piece could not be sent this session, {@code null} when it didn't fail. */
    public @Nullable String failure(String id) {
        return failures.get(id);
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

    /** No request on its way, and the pace and the retry wait allow the next. */
    private boolean isFree(long now) {
        return !stopped && inFlight == null && pacer.ready(now) && now >= notBefore;
    }

    private void sendPicture(Job job, long now, Api api) {
        Picture picture = cache.picture(job.id());
        if (picture == null || !(picture.needsSending() || job.again())) {
            // Sent another way meanwhile: nothing to send
            done(job);
            return;
        }
        byte[] colors = cache.colors(job.id());
        if (colors == null) {
            fail(job, "Its picture is no longer on disk.");
            return;
        }
        Link link = picture.link();
        MapArtReport report = MapArtReport.of(picture, link, colors);
        request(job, now, api.picture(report.toJson()), published -> {
            cache.sent(job.id(), link, report.seen(), published, now);
        });
    }

    private void sendPiece(Job job, long now, Api api) {
        Piece piece = cache.piece(job.id());
        if (piece == null || !piece.needsSending() || cache.isSubPiece(piece)) {
            // Gone, sent another way, or a part of a bigger one found since it was queued
            done(job);
            return;
        }
        // Its maps go first: any not sent yet that doesn't wait in the queue goes in front of it
        List<String> missing = piece.layout().hashes().stream()
                .filter(hash -> {
                    Picture map = cache.picture(hash);
                    return map != null && !map.isSent() && !queued.contains(hash);
                })
                .toList();
        if (missing.stream().anyMatch(failures::containsKey)) {
            fail(job, "Some of its maps could not be sent.");
            return;
        }
        if (!missing.isEmpty()) {
            missing.reversed().forEach(hash -> queue(new Job(false, hash, false), true));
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
        CompletableFuture<?> unused = answer.whenCompleteAsync(
                (published, error) -> {
                    inFlight = null;
                    if (error == null) {
                        boolean live = Boolean.TRUE.equals(published);
                        took.accept(live);
                        done(job);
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
            if (status == CONFLICT && job.piece() && retriedPieces.add(job.id())) {
                refusal.missing().stream()
                        .filter(hash -> cache.picture(hash) != null)
                        .toList()
                        .reversed()
                        .forEach(hash -> {
                            jobs.removeIf(
                                    waiting -> !waiting.piece() && waiting.id().equals(hash));
                            queued.remove(hash);
                            queue(new Job(false, hash, true), true);
                        });
                return;
            }
            if (status < SERVER_ERROR) {
                LOG.warn("The sync server refused map art {}: {}", job.id(), refusal.getMessage());
                fail(job, "Refused by the server (" + refusal.getMessage() + ").");
                return;
            }
        }
        int tried = tries.merge(job.id(), 1, Integer::sum);
        LOG.debug("Map art {} not sent (try {}): {}", job.id(), tried, cause.toString());
        if (tried >= TRIES) {
            fail(job, "Could not reach the sync server.");
            return;
        }
        notBefore = now + RETRY_MS;
    }

    private void fail(Job job, String reason) {
        done(job);
        failures.put(job.id(), reason);
        told.accept(Outcome.FAILED);
    }

    private void done(Job job) {
        jobs.remove(job);
        queued.remove(job.id());
        tries.remove(job.id());
    }
}
