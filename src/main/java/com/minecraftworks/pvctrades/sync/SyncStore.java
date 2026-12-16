package com.minecraftworks.pvctrades.sync;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;

/**
 * The account's entries as this device knows them: what the server last said
 * ({@code known}) with the changes it has not acknowledged yet on top. A collection
 * keeps its entries in the server's order (by revision: a changed entry goes last),
 * which breaks the route planner's ties as on the website. A collection's view is worked out once and kept
 * until anything changes: the route reads the cart every tick.
 */
final class SyncStore {
    private final Map<String, Map<String, JsonElement>> known = new HashMap<>();
    private final LinkedHashMap<Long, List<Entry>> pending = new LinkedHashMap<>();
    /** The collections' views since the last change. */
    private final Map<String, Map<String, JsonElement>> views = new HashMap<>();

    void clearKnown() {
        views.clear();
        known.clear();
    }

    void applyKnown(Iterable<Entry> entries) {
        views.clear();
        for (Entry entry : entries) {
            Map<String, JsonElement> collection = known.computeIfAbsent(entry.c(), c -> new LinkedHashMap<>());
            collection.remove(entry.k());
            if (!entry.isDeletion()) {
                collection.put(entry.k(), entry.v());
            }
        }
    }

    void addPending(long id, List<Entry> ops) {
        views.clear();
        pending.put(id, List.copyOf(ops));
    }

    /** Removes a pending message; when {@code keep}, its changes become known. */
    void resolvePending(long id, boolean keep) {
        views.clear();
        List<Entry> ops = pending.remove(id);
        if (ops != null && keep) {
            applyKnown(ops);
        }
    }

    Map<Long, List<Entry>> pending() {
        return pending;
    }

    void clear() {
        views.clear();
        known.clear();
        pending.clear();
    }

    /** A collection as it will be once the pending changes are applied (unmodifiable: the same map until a change). */
    Map<String, JsonElement> view(String collection) {
        Map<String, JsonElement> kept = views.get(collection);
        if (kept == null) {
            kept = Collections.unmodifiableMap(computeView(collection));
            views.put(collection, kept);
        }
        return kept;
    }

    private Map<String, JsonElement> computeView(String collection) {
        Map<String, JsonElement> result = new LinkedHashMap<>(known.getOrDefault(collection, Map.of()));
        for (List<Entry> ops : pending.values()) {
            for (Entry entry : ops) {
                if (!entry.c().equals(collection)) {
                    continue;
                }
                result.remove(entry.k());
                if (!entry.isDeletion()) {
                    result.put(entry.k(), entry.v());
                }
            }
        }
        return result;
    }
}
