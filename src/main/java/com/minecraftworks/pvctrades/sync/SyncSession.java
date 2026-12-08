package com.minecraftworks.pvctrades.sync;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongSupplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

/**
 * The device's side of sync protocol version 1, without the network: builds
 * the messages to send and applies the ones received. Not thread-safe: use
 * it from one thread (the client thread).
 */
public final class SyncSession {
    public static final int PROTOCOL_VERSION = 1;

    /** What a received message asks of the caller. */
    public record Reaction(
            List<String> replies,
            boolean changed,
            boolean welcomed,
            boolean revoked,
            @Nullable String error) {
        static final Reaction NONE = new Reaction(List.of(), false, false, false, null);
    }

    private final SyncStore store = new SyncStore();
    private final LongSupplier ids;
    private @Nullable Long revision;
    private boolean ready;
    private int watchers;

    /** @param ids makes message ids, unique for the device (random integers up to 2^53) */
    public SyncSession(LongSupplier ids) {
        this.ids = ids;
    }

    /** The first message on a new connection. */
    public String hello(String token) {
        JsonObject hello = new JsonObject();
        hello.addProperty("type", "hello");
        hello.addProperty("v", PROTOCOL_VERSION);
        hello.addProperty("token", token);
        if (revision != null) {
            hello.addProperty("since", revision);
        }
        return hello.toString();
    }

    /**
     * Queues changes; they show in {@link #collection} at once.
     *
     * @return the message to send now, or empty while not connected (it is sent after the next welcome)
     */
    public Optional<String> change(List<Entry> ops) {
        if (ops.isEmpty()) {
            return Optional.empty();
        }
        long id = ids.getAsLong();
        store.addPending(id, ops);
        return ready ? Optional.of(opsMessage(id, ops)) : Optional.empty();
    }

    /** Applies a message from the server. Unknown types and fields are ignored. */
    public Reaction receive(String text) {
        JsonObject message;
        try {
            message = JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            return Reaction.NONE;
        }
        String type = message.has("type") ? message.get("type").getAsString() : "";
        return switch (type) {
            case "welcome" -> welcome(message);
            case "changes" -> {
                store.applyKnown(entries(message));
                seen(message);
                yield new Reaction(List.of(), true, false, false, null);
            }
            case "ack" -> {
                store.resolvePending(message.get("id").getAsLong(), true);
                seen(message);
                yield new Reaction(List.of(), true, false, false, null);
            }
            case "error" -> {
                String code = message.has("code") ? message.get("code").getAsString() : "unknown";
                boolean refused = message.has("id");
                if (refused) {
                    store.resolvePending(message.get("id").getAsLong(), false);
                }
                yield new Reaction(List.of(), refused, false, false, code);
            }
            case "watchers" -> {
                watchers = message.get("count").getAsInt();
                yield Reaction.NONE;
            }
            case "revoked" -> new Reaction(List.of(), false, false, true, null);
            default -> Reaction.NONE;
        };
    }

    /** The connection closed: changes wait for the next welcome. */
    public void disconnected() {
        ready = false;
        watchers = 0;
    }

    /** Forgets everything, e.g. when the device is unpaired. */
    public void reset() {
        store.clear();
        revision = null;
        ready = false;
        watchers = 0;
    }

    /** A collection with the pending changes applied. */
    public Map<String, JsonElement> collection(String name) {
        return store.view(name);
    }

    /** Whether the server welcomed this connection (the data is current). */
    public boolean isReady() {
        return ready;
    }

    /** The number of other connected devices. */
    public int watchers() {
        return watchers;
    }

    private Reaction welcome(JsonObject message) {
        boolean full = message.has("full") && message.get("full").getAsBoolean();
        if (full) {
            store.clearKnown();
        }
        if (message.has("applied")) {
            for (JsonElement id : message.getAsJsonArray("applied")) {
                // Applied but the acknowledgement was lost: the entries below include it
                store.resolvePending(id.getAsLong(), !full);
            }
        }
        store.applyKnown(entries(message));
        revision = message.get("rev").getAsLong();
        watchers = message.has("watchers") ? message.get("watchers").getAsInt() : 0;
        ready = true;
        List<String> replies = new ArrayList<>();
        for (Map.Entry<Long, List<Entry>> pending : store.pending().entrySet()) {
            replies.add(opsMessage(pending.getKey(), pending.getValue()));
        }
        return new Reaction(replies, true, true, false, null);
    }

    private void seen(JsonObject message) {
        if (message.has("rev")) {
            long rev = message.get("rev").getAsLong();
            revision = revision == null ? rev : Math.max(revision, rev);
        }
    }

    private static List<Entry> entries(JsonObject message) {
        List<Entry> entries = new ArrayList<>();
        if (message.has("entries")) {
            for (JsonElement entry : message.getAsJsonArray("entries")) {
                entries.add(Entry.fromJson(entry.getAsJsonObject()));
            }
        }
        return entries;
    }

    private static String opsMessage(long id, List<Entry> ops) {
        JsonObject message = new JsonObject();
        message.addProperty("type", "ops");
        message.addProperty("id", id);
        JsonArray array = new JsonArray();
        for (Entry op : ops) {
            array.add(op.toJson());
        }
        message.add("ops", array);
        return message.toString();
    }
}
