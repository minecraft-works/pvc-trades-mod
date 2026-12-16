package com.minecraftworks.pvctrades.sync;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;

/**
 * The WebSocket to the sync Worker: reconnects with backoff (1 s doubling to
 * 60 s, with jitter), pings every 50 s, and hands every event to one thread.
 */
public final class SyncConnection {
    /** Close codes after which the token is no good: don't reconnect. */
    public static final int CLOSE_UNAUTHORIZED = 4001;

    public static final int CLOSE_REVOKED = 4003;

    private static final long PING_SECONDS = 50;
    private static final long MAX_BACKOFF_MS = 60_000;
    /** Closing waits this long at most for the messages being sent. */
    private static final long CLOSE_WAIT_SECONDS = 2;
    /** Keeps the connection open between messages; the server answers {@code pong}. */
    static final String PING = "{\"type\":\"ping\"}";

    /** Connection events, called on the executor given to the constructor. */
    public interface Events {
        void opened();

        void message(String text);

        void closed(int code);
    }

    private final HttpClient http =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "PVC Trades sync");
        thread.setDaemon(true);
        return thread;
    });
    private final Executor executor;
    private final Events events;

    private @Nullable URI uri;
    private @Nullable WebSocket socket;
    private CompletableFuture<?> sending = CompletableFuture.completedFuture(null);
    private @Nullable ScheduledFuture<?> ping;
    private @Nullable ScheduledFuture<?> retry;
    private int generation;
    private int attempts;
    private boolean wanted;

    public SyncConnection(Executor executor, Events events) {
        this.executor = executor;
        this.events = events;
    }

    /** The WebSocket address for an account: {@code wss://…/ws?a=<account id>}, relative to the sync URL. */
    public static URI socketUri(URI base, String token) {
        String accountId = token.substring(0, Math.max(0, token.indexOf('.')));
        URI http = SyncApi.directory(base).resolve("ws?a=" + accountId);
        String scheme = "http".equals(http.getScheme()) ? "ws" : "wss";
        return URI.create(scheme + http.toString().substring(http.getScheme().length()));
    }

    public synchronized void start(URI socketUri) {
        stop();
        uri = socketUri;
        wanted = true;
        attempts = 0;
        connect();
    }

    public synchronized void stop() {
        wanted = false;
        generation++;
        cancelTimers();
        WebSocket open = socket;
        if (open != null) {
            // After what is being sent, such as the presence that says the player left
            CompletableFuture<?> unused = sending.handle((ignored, error) -> null)
                    .completeOnTimeout(null, CLOSE_WAIT_SECONDS, TimeUnit.SECONDS)
                    .thenRun(() -> close(open, "bye"));
            socket = null;
        }
    }

    public synchronized boolean isOpen() {
        return socket != null;
    }

    /** The server welcomed the connection: the next drop retries after 1 s again. */
    public synchronized void resetBackoff() {
        attempts = 0;
    }

    public synchronized void send(String text) {
        WebSocket target = socket;
        if (target == null) {
            return;
        }
        // A WebSocket takes one message at a time
        sending = sending.handle((ignored, error) -> null).thenCompose(ignored -> target.sendText(text, true));
    }

    private synchronized void connect() {
        URI target = uri;
        if (target == null) {
            return;
        }
        int current = ++generation;
        CompletableFuture<?> unused = http.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .buildAsync(target, new Listener(current))
                .whenComplete((ws, error) -> {
                    if (error != null) {
                        closed(current, -1);
                    }
                });
    }

    private synchronized boolean opened(int current, WebSocket ws) {
        if (current != generation) {
            close(ws, "stale");
            return false;
        }
        socket = ws;
        sending = CompletableFuture.completedFuture(null);
        ping = timer.scheduleAtFixedRate(() -> send(PING), PING_SECONDS, PING_SECONDS, TimeUnit.SECONDS);
        return true;
    }

    private synchronized void closed(int current, int code) {
        if (current != generation) {
            return;
        }
        generation++;
        socket = null;
        cancelTimers();
        boolean fatal = code == CLOSE_UNAUTHORIZED || code == CLOSE_REVOKED;
        if (wanted && !fatal) {
            long backoff = Math.min(MAX_BACKOFF_MS, 1000L << Math.min(attempts++, 6));
            long delay = backoff / 2 + ThreadLocalRandom.current().nextLong(backoff / 2 + 1);
            retry = timer.schedule(this::connect, delay, TimeUnit.MILLISECONDS);
        }
        executor.execute(() -> events.closed(code));
    }

    private synchronized boolean isCurrent(int current) {
        return current == generation;
    }

    private void cancelTimers() {
        ScheduledFuture<?> pinging = ping;
        if (pinging != null) {
            pinging.cancel(false);
            ping = null;
        }
        ScheduledFuture<?> retrying = retry;
        if (retrying != null) {
            retrying.cancel(false);
            retry = null;
        }
    }

    /** Closes a socket; one that cannot say goodbye is dropped. */
    private static void close(WebSocket ws, String reason) {
        CompletableFuture<?> unused = ws.sendClose(WebSocket.NORMAL_CLOSURE, reason)
                .whenComplete((closed, error) -> {
                    if (error != null) {
                        ws.abort();
                    }
                });
    }

    private final class Listener implements WebSocket.Listener {
        private final int current;
        private final StringBuilder text = new StringBuilder();

        Listener(int current) {
            this.current = current;
        }

        @Override
        public void onOpen(WebSocket ws) {
            if (opened(current, ws)) {
                executor.execute(() -> {
                    if (isCurrent(current)) {
                        events.opened();
                    }
                });
            }
            ws.request(1);
        }

        @Override
        public @Nullable CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                String message = text.toString();
                text.setLength(0);
                executor.execute(() -> {
                    if (isCurrent(current)) {
                        events.message(message);
                    }
                });
            }
            ws.request(1);
            return null;
        }

        @Override
        public @Nullable CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
            closed(current, statusCode);
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            closed(current, -1);
        }
    }
}
