package com.minecraftworks.pvctrades;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtPieceReport;
import com.minecraftworks.pvctrades.mapart.MapArtReport;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Adds a larger picture to the website: first each of its maps the website doesn't have ({@code POST /map-art}),
 * then the piece ({@code POST /map-art/piece}). A 409 names maps still missing: they are sent and the piece tried
 * once more. A 429 waits a minute and goes on. Used on the client thread.
 */
final class PieceUpload {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    private static final long WAIT_SECONDS = 60;
    private static final int CONFLICT = 409;
    private static final int TOO_MANY = 429;

    private final SyncApi api;
    private final String token;
    private final MapArtCache cache;
    private final Piece piece;
    private final LongSupplier clock;
    private final Executor clientThread;
    private final BiConsumer<MapArtController.Sent, String> done;
    private final Deque<String> queue = new ArrayDeque<>();
    private int sent;
    private int total;
    private boolean retried;
    private boolean finished;
    private String progress = "Adding…";

    /** @param done told how it went, with a line for the player */
    PieceUpload(
            SyncApi api,
            String token,
            MapArtCache cache,
            Piece piece,
            LongSupplier clock,
            Executor clientThread,
            BiConsumer<MapArtController.Sent, String> done) {
        this.api = api;
        this.token = token;
        this.cache = cache;
        this.piece = piece;
        this.clock = clock;
        this.clientThread = clientThread;
        this.done = done;
        for (String hash : piece.layout().hashes()) {
            Picture picture = cache.picture(hash);
            if (picture != null && picture.state() == Picture.State.NEW) {
                queue.add(hash);
            }
        }
        total = queue.size() + 1;
    }

    void start() {
        step();
    }

    String key() {
        return piece.key();
    }

    /** e.g. "Adding 3 of 7…" */
    String progress() {
        return progress;
    }

    boolean isFinished() {
        return finished;
    }

    /** Stops after the request on its way, e.g. on leaving the server. */
    void cancel() {
        finished = true;
    }

    private void step() {
        if (finished) {
            return;
        }
        String hash = queue.peek();
        if (hash == null) {
            sendPiece();
            return;
        }
        Picture picture = cache.picture(hash);
        byte[] colors = picture == null ? null : cache.colors(hash);
        if (picture == null || colors == null) {
            // Forgotten or no longer on disk: the Worker says so if it lacks it
            queue.poll();
            total--;
            step();
            return;
        }
        progress = "Adding " + (sent + 1) + " of " + total + "…";
        Link link = picture.link();
        MapArtReport report = MapArtReport.of(picture, link, colors);
        CompletableFuture<?> unused = api.reportMapArt(token, report.toJson())
                .whenCompleteAsync(
                        (published, error) -> {
                            if (error != null) {
                                refused(error, this::step);
                                return;
                            }
                            cache.sent(hash, link, report.seen(), Boolean.TRUE.equals(published), clock.getAsLong());
                            queue.poll();
                            sent++;
                            step();
                        },
                        clientThread);
    }

    private void sendPiece() {
        if (finished) {
            return;
        }
        progress = "Adding " + total + " of " + total + "…";
        MapArtPieceReport report = MapArtPieceReport.of(piece);
        CompletableFuture<?> unused = api.reportMapArtPiece(token, report.toJson())
                .whenCompleteAsync(
                        (published, error) -> {
                            if (error == null) {
                                boolean live = Boolean.TRUE.equals(published);
                                cache.pieceSent(piece.key(), report.seen(), live, clock.getAsLong());
                                String what = describe();
                                finish(
                                        live ? MapArtController.Sent.PUBLISHED : MapArtController.Sent.PENDING,
                                        live
                                                ? "Added " + what + " to PVC Trades. The website shows it within a"
                                                        + " few minutes."
                                                : "Sent " + what + " for review: the website shows it once the site"
                                                        + " owner trusts your account.");
                                return;
                            }
                            if (SyncApi.cause(error) instanceof SyncApi.SyncApiException refused
                                    && refused.status() == CONFLICT
                                    && !retried) {
                                retried = true;
                                for (String hash : refused.missing()) {
                                    if (cache.picture(hash) != null && !queue.contains(hash)) {
                                        queue.add(hash);
                                    }
                                }
                                if (queue.isEmpty()) {
                                    finish(
                                            MapArtController.Sent.FAILED,
                                            "Could not add the larger picture: some of its maps are no longer"
                                                    + " collected. Walk past the wall again.");
                                    return;
                                }
                                total += queue.size();
                                step();
                                return;
                            }
                            refused(error, this::sendPiece);
                        },
                        clientThread);
    }

    /** A refused request: after a minute again on 429, else the end. */
    private void refused(Throwable error, Runnable again) {
        if (SyncApi.cause(error) instanceof SyncApi.SyncApiException refused && refused.status() == TOO_MANY) {
            progress = "Waiting a minute (" + sent + " of " + total + ")…";
            CompletableFuture.delayedExecutor(WAIT_SECONDS, TimeUnit.SECONDS, clientThread)
                    .execute(again);
            return;
        }
        LOG.warn("Could not send the larger map art picture", error);
        finish(
                MapArtController.Sent.FAILED,
                "Could not add the larger picture: " + MapArtController.reason(SyncApi.cause(error)));
    }

    private void finish(MapArtController.Sent outcome, String line) {
        finished = true;
        done.accept(outcome, line);
    }

    /** e.g. "the larger picture “Sunset” (3 × 2 maps)" */
    private String describe() {
        return "the larger picture" + (piece.name().isEmpty() ? "" : " “" + piece.name() + "”") + " ("
                + piece.layout().describe() + ")";
    }
}
