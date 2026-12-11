package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
 * Adds map art to the website one request at a time, paced by a {@link RequestPacer}: pictures
 * ({@code POST /map-art}, with the link each has) and larger pictures (their maps first, then
 * {@code POST /map-art/piece}; a 409 sends the maps it names and tries the piece once more). A 429 waits a minute and
 * goes on; a network error or a server error is tried {@link #TRIES} times, {@link #RETRY_MS} apart; any other refusal
 * fails that one at once. A failed picture stays not sent, with its reason ({@link #failure}). Adding while a run goes
 * joins it; a run ends when nothing is left, with one {@link Result}. Used on one thread: {@link #tick} drives it.
 */
public final class MapArtSendQueue {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Tries of a picture or piece before it fails, when the network or the server fails. */
    public static final int TRIES = 3;
    /** Wait before trying again after a network error or a server error. */
    public static final long RETRY_MS = 15_000;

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

    /**
     * How a run went.
     *
     * @param pictures pictures added (published or waiting for review)
     * @param pieces larger pictures added
     * @param pending of those, how many wait for review (an account the site owner doesn't trust yet)
     * @param failed pictures and pieces that could not be added
     * @param stopped jobs left when the run was cancelled
     */
    public record Result(int pictures, int pieces, int pending, int failed, int stopped) {
        /** The one chat line of a run, e.g. "Added 38 map art pictures to PVC Trades, 2 failed." */
        public String text() {
            int added = pictures + pieces;
            StringBuilder line = new StringBuilder();
            if (added == 0) {
                line.append(failed > 0 ? "Could not add " + count(failed, "map art picture") : "Added nothing");
                line.append(stopped > 0 ? "; stopped, " + stopped + " not added." : ".");
                return line.toString();
            }
            line.append(pending == added ? "Sent " : "Added ");
            line.append(count(pictures, "map art picture"));
            if (pieces > 0) {
                line.append(pictures > 0 ? " and " : "").append(count(pieces, "larger picture"));
            }
            line.append(" to PVC Trades");
            if (pending == added) {
                line.append(", waiting for review");
            } else if (pending > 0) {
                line.append(", ").append(pending).append(" waiting for review");
            }
            if (failed > 0) {
                line.append(", ").append(failed).append(" failed");
            }
            if (stopped > 0) {
                line.append("; stopped, ").append(stopped).append(" not added");
            }
            return line.append('.').toString();
        }

        private static String count(int amount, String what) {
            return amount == 0 ? "" : amount + " " + what + (amount == 1 ? "" : "s");
        }
    }

    /**
     * A picture (by hash) or a larger picture (by key) to add.
     *
     * @param again a picture a larger picture's 409 named: sent even when it was sent before
     */
    private record Job(boolean piece, String id, boolean again) {
        Job(boolean piece, String id) {
            this(piece, id, false);
        }
    }

    private final MapArtCache cache;
    private final RequestPacer pacer;
    private final Executor executor;
    private final Consumer<Result> finished;
    private final Deque<Job> jobs = new ArrayDeque<>();
    private final Map<String, Integer> tries = new HashMap<>();
    private final Map<String, String> failures = new HashMap<>();
    private final Set<String> retriedPieces = new HashSet<>();
    private @Nullable Job inFlight;
    private long notBefore = Long.MIN_VALUE;
    private boolean cancelled;
    private int total;
    private int done;
    private int pictures;
    private int pieces;
    private int pending;
    private int failed;

    /**
     * @param executor runs the answers' handling (the client thread)
     * @param finished told how a run went, once at its end
     */
    public MapArtSendQueue(MapArtCache cache, RequestPacer pacer, Executor executor, Consumer<Result> finished) {
        this.cache = cache;
        this.pacer = pacer;
        this.executor = executor;
        this.finished = finished;
    }

    /**
     * Adds pictures and larger pictures to the run (or starts one); those queued already, and pictures with nothing
     * to add, are left out. A larger picture none of whose maps is queued is added too when all its maps that aren't
     * sent are: it goes after them.
     *
     * @param hashes pictures' hashes
     * @param keys larger pictures' keys
     * @return how many joined the queue
     */
    public int add(Collection<String> hashes, Collection<String> keys) {
        int before = jobs.size();
        Set<String> queued = queuedIds(false);
        for (String hash : hashes) {
            Picture picture = cache.picture(hash);
            if (picture != null && picture.canAdd() && queued.add(hash)) {
                jobs.add(new Job(false, hash));
                failures.remove(hash);
            }
        }
        Set<String> wanted = new LinkedHashSet<>(keys);
        for (Piece piece : cache.pieces()) {
            if (!piece.canAdd() || wanted.contains(piece.key()) || cache.isSubPiece(piece)) {
                continue;
            }
            boolean all = true;
            boolean any = false;
            for (String hash : piece.layout().hashes()) {
                Picture map = cache.picture(hash);
                boolean sent = map != null && map.isSent();
                any |= hashes.contains(hash);
                all &= sent || queued.contains(hash);
            }
            if (all && any) {
                wanted.add(piece.key());
            }
        }
        Set<String> queuedPieces = queuedIds(true);
        for (String key : wanted) {
            Piece piece = cache.piece(key);
            if (piece != null && piece.canAdd() && !cache.isSubPiece(piece) && queuedPieces.add(key)) {
                jobs.add(new Job(true, key));
                failures.remove(key);
            }
        }
        int joined = jobs.size() - before;
        total += joined;
        return joined;
    }

    /** Whether a run goes. */
    public boolean isRunning() {
        return !jobs.isEmpty() || inFlight != null;
    }

    /** Whether a picture's hash or a piece's key waits or is being sent. */
    public boolean isQueued(String id) {
        Job current = inFlight;
        return (current != null && current.id().equals(id))
                || jobs.stream().anyMatch(job -> job.id().equals(id));
    }

    /** Why a picture or piece could not be added in the last run, {@code null} when it didn't fail. */
    public @Nullable String failure(String id) {
        return failures.get(id);
    }

    /** e.g. "Adding 7 of 40…", "Waiting a minute (6 of 40)…" */
    public String progress(long now) {
        if (!pacer.ready(now) && pacer.next() - now > RequestPacer.GAP_MS) {
            return "Waiting a minute (" + done + " of " + total + ")…";
        }
        return "Adding " + Math.min(done + 1, total) + " of " + total + "…";
    }

    /** Stops after the request on its way: what waits stays not sent. */
    public void cancel() {
        cancelled = true;
        if (inFlight == null) {
            end();
        }
    }

    /**
     * Sends the next request when the pacer and the retry wait allow, one at a time.
     *
     * @param api the Worker, {@code null} while the game can't send (not paired, or not on the trade server): the run
     *     waits
     */
    public void tick(long now, @Nullable Api api) {
        if (api == null || inFlight != null || jobs.isEmpty() || !pacer.ready(now) || now < notBefore) {
            return;
        }
        Job job = jobs.peek();
        if (job == null) {
            return;
        }
        if (job.piece()) {
            sendPiece(job, now, api);
        } else {
            sendPicture(job, now, api);
        }
    }

    private void sendPicture(Job job, long now, Api api) {
        Picture picture = cache.picture(job.id());
        byte[] colors = picture == null ? null : cache.colors(job.id());
        if (picture == null || !(picture.canAdd() || job.again())) {
            // Forgotten, or sent another way meanwhile: nothing to send
            skip(job);
            return;
        }
        if (colors == null) {
            fail(job, "Its picture is no longer on disk.");
            return;
        }
        Link link = picture.link();
        MapArtReport report = MapArtReport.of(picture, link, colors);
        request(job, now, api.picture(report.toJson()), published -> {
            cache.sent(job.id(), link, report.seen(), published, now);
            pictures++;
            if (!published) {
                pending++;
            }
        });
    }

    private void sendPiece(Job job, long now, Api api) {
        Piece piece = cache.piece(job.id());
        if (piece == null || !piece.canAdd() || cache.isSubPiece(piece)) {
            // Gone, sent another way, or a part of a bigger one found since it was queued
            skip(job);
            return;
        }
        // Its maps go first: any not sent yet that doesn't wait in the queue goes in front of it
        Set<String> queued = queuedIds(false);
        List<String> missing = piece.layout().hashes().stream()
                .filter(hash -> {
                    Picture map = cache.picture(hash);
                    return map != null && !map.isSent() && !queued.contains(hash);
                })
                .toList();
        if (missing.stream().anyMatch(failures::containsKey)) {
            fail(job, "Some of its maps could not be added.");
            return;
        }
        if (!missing.isEmpty()) {
            jobs.poll();
            jobs.addFirst(job);
            missing.reversed().forEach(hash -> jobs.addFirst(new Job(false, hash)));
            total += missing.size();
            tick(now, api);
            return;
        }
        MapArtPieceReport report = MapArtPieceReport.of(piece);
        request(job, now, api.piece(report.toJson()), published -> {
            cache.pieceSent(job.id(), report.seen(), published, now);
            pieces++;
            if (!published) {
                pending++;
            }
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
                        jobs.remove(job);
                        tries.remove(job.id());
                        took.accept(Boolean.TRUE.equals(published));
                        done++;
                    } else {
                        refused(job, now, error);
                    }
                    if (cancelled || jobs.isEmpty()) {
                        end();
                    }
                },
                executor);
    }

    private void refused(Job job, long now, Throwable error) {
        Throwable cause = SyncApi.cause(error);
        if (cause instanceof SyncApi.SyncApiException refusal) {
            if (refusal.status() == TOO_MANY) {
                pacer.tooMany(now);
                return;
            }
            if (refusal.status() == CONFLICT && job.piece() && retriedPieces.add(job.id())) {
                List<String> missing = refusal.missing().stream()
                        .filter(hash -> cache.picture(hash) != null)
                        .toList();
                missing.reversed().forEach(hash -> jobs.addFirst(new Job(false, hash, true)));
                total += missing.size();
                return;
            }
            if (refusal.status() < SERVER_ERROR) {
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
        jobs.remove(job);
        tries.remove(job.id());
        failures.put(job.id(), reason);
        failed++;
        done++;
        endIfIdle();
    }

    private void skip(Job job) {
        jobs.remove(job);
        total--;
        endIfIdle();
    }

    private void endIfIdle() {
        if (jobs.isEmpty() && inFlight == null) {
            end();
        }
    }

    private void end() {
        int stopped = cancelled ? jobs.size() : 0;
        jobs.clear();
        Result result = new Result(pictures, pieces, pending, failed, stopped);
        boolean any = total > 0 || stopped > 0;
        cancelled = false;
        total = 0;
        done = 0;
        pictures = 0;
        pieces = 0;
        pending = 0;
        failed = 0;
        retriedPieces.clear();
        tries.clear();
        notBefore = Long.MIN_VALUE;
        if (any) {
            finished.accept(result);
        }
    }

    private Set<String> queuedIds(boolean piece) {
        Set<String> ids = new HashSet<>();
        for (Job job : jobs) {
            if (job.piece() == piece) {
                ids.add(job.id());
            }
        }
        Job current = inFlight;
        if (current != null && current.piece() == piece) {
            ids.add(current.id());
        }
        return ids;
    }
}
