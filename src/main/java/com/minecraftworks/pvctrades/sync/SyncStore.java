package com.minecraftworks.pvctrades.sync;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonElement;

/**
 * The account's entries as this device knows them: what the server last said
 * ({@code known}) with the changes it has not acknowledged yet on top.
 */
final class SyncStore {
    private final Map<String, Map<String, JsonElement>> known = new HashMap<>();
    private final LinkedHashMap<Long, List<Entry>> pending = new LinkedHashMap<>();

    void clearKnown() {
        known.clear();
    }

    void applyKnown(Iterable<Entry> entries) {
        for (Entry entry : entries) {
            Map<String, JsonElement> collection = known.computeIfAbsent(entry.c(), c -> new HashMap<>());
            if (entry.isDeletion()) {
                collection.remove(entry.k());
            } else {
                collection.put(entry.k(), entry.v());
            }
        }
    }

    void addPending(long id, List<Entry> ops) {
        pending.put(id, List.copyOf(ops));
    }

    /** Removes a pending message; when {@code keep}, its changes become known. */
    void resolvePending(long id, boolean keep) {
        List<Entry> ops = pending.remove(id);
        if (ops != null && keep) {
            applyKnown(ops);
        }
    }

    Map<Long, List<Entry>> pending() {
        return pending;
    }

    void clear() {
        known.clear();
        pending.clear();
    }

    /** A collection as it will be once the pending changes are applied. */
    Map<String, JsonElement> view(String collection) {
        Map<String, JsonElement> result = new HashMap<>(known.getOrDefault(collection, Map.of()));
        for (List<Entry> ops : pending.values()) {
            for (Entry entry : ops) {
                if (!entry.c().equals(collection)) {
                    continue;
                }
                if (entry.isDeletion()) {
                    result.remove(entry.k());
                } else {
                    result.put(entry.k(), entry.v());
                }
            }
        }
        return result;
    }
}
