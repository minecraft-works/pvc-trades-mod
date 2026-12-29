package com.minecraftworks.pvctrades.sync;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /**
     * The collections of protocol version 1; a newer server's entries of another are ignored, as the web app does
     * (docs/sync-protocol.md).
     */
    public static final Set<String> COLLECTIONS =
            Set.of("cart", "route", "progress", "watchlist", "hidden", "prefs", "bookmarks");

    /** JSON numbers are exact up to 2^53 - 1 (ids, revisions). */
    private static final double MAX_SAFE_INTEGER = 9_007_199_254_740_991d;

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

    /**
     * Applies a message from the server. Unknown types and fields are ignored, and so are entries of collections this
     * version doesn't know and a known message whose fields it can't read (a newer server's, docs/sync-protocol.md).
     * {@code devices} (the account's devices changed) needs nothing: the mod shows neither the device list nor a code.
     */
    public Reaction receive(String text) {
        JsonObject message;
        try {
            message = JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
            return Reaction.NONE;
        }
        String type = text(message, "type");
        return switch (type == null ? "" : type) {
            case "welcome" -> welcome(message);
            case "changes" -> {
                store.applyKnown(entries(message));
                seen(message);
                yield new Reaction(List.of(), true, false, false, null);
            }
            case "ack" -> {
                Long id = number(message, "id");
                if (id == null) {
                    yield Reaction.NONE;
                }
                store.resolvePending(id, true);
                seen(message);
                yield new Reaction(List.of(), true, false, false, null);
            }
            case "error" -> {
                String code = text(message, "code");
                Long id = number(message, "id");
                if (id != null) {
                    store.resolvePending(id, false);
                }
                yield new Reaction(List.of(), id != null, false, false, code == null ? "unknown" : code);
            }
            case "watchers" -> {
                Long count = number(message, "count");
                if (count != null) {
                    watchers = Math.clamp(count, 0, Integer.MAX_VALUE);
                }
                yield Reaction.NONE;
            }
            case "revoked" -> new Reaction(List.of(), false, false, true, null);
            // Also "devices" (a device joined or was removed, ADR-068 in the web repository): nothing here lists them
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
        Long rev = number(message, "rev");
        if (rev == null) {
            return Reaction.NONE;
        }
        boolean full = flag(message, "full");
        if (full) {
            store.clearKnown();
        }
        for (JsonElement id : array(message, "applied")) {
            Long applied = number(id);
            if (applied != null) {
                // Applied but the acknowledgement was lost: the entries below include it
                store.resolvePending(applied, !full);
            }
        }
        store.applyKnown(entries(message));
        revision = rev;
        Long count = number(message, "watchers");
        watchers = count == null ? 0 : Math.clamp(count, 0, Integer.MAX_VALUE);
        ready = true;
        List<String> replies = new ArrayList<>();
        for (Map.Entry<Long, List<Entry>> pending : store.pending().entrySet()) {
            replies.add(opsMessage(pending.getKey(), pending.getValue()));
        }
        return new Reaction(replies, true, true, false, null);
    }

    private void seen(JsonObject message) {
        Long rev = number(message, "rev");
        if (rev != null) {
            revision = revision == null ? rev : Math.max(revision, rev);
        }
    }

    /** The message's entries this version can read: of a known collection, with a key. */
    private static List<Entry> entries(JsonObject message) {
        List<Entry> entries = new ArrayList<>();
        for (JsonElement element : array(message, "entries")) {
            Entry entry = element.isJsonObject() ? Entry.read(element.getAsJsonObject()) : null;
            if (entry != null && COLLECTIONS.contains(entry.c())) {
                entries.add(entry);
            }
        }
        return entries;
    }

    private static Iterable<JsonElement> array(JsonObject message, String field) {
        JsonElement value = message.get(field);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : List.of();
    }

    private static @Nullable String text(JsonObject message, String field) {
        JsonElement value = message.get(field);
        return value != null
                        && value.isJsonPrimitive()
                        && value.getAsJsonPrimitive().isString()
                ? value.getAsString()
                : null;
    }

    /** Whether the field is {@code true}. */
    private static boolean flag(JsonObject message, String field) {
        JsonElement value = message.get(field);
        return value != null
                && value.isJsonPrimitive()
                && value.getAsJsonPrimitive().isBoolean()
                && value.getAsBoolean();
    }

    private static @Nullable Long number(JsonObject message, String field) {
        JsonElement value = message.get(field);
        return value == null ? null : number(value);
    }

    /** A whole number, {@code null} for anything else. */
    private static @Nullable Long number(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return null;
        }
        double number = value.getAsDouble();
        return number == Math.rint(number) && Math.abs(number) <= MAX_SAFE_INTEGER ? (long) number : null;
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
