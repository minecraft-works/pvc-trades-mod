package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Frame places of sent pictures and pieces waiting to go to the website with {@code POST /map-art/seen}: at most
 * {@link #MAX} (the oldest go first), one per place (a place near one queued for the same picture is that place),
 * sent {@link #MAX_PER_REQUEST} at a time.
 */
public final class PlaceQueue {
    /** Most places waiting. */
    public static final int MAX = 200;
    /** Most places in one request. */
    public static final int MAX_PER_REQUEST = 32;

    /**
     * A place to report.
     *
     * @param piece whether {@code id} is a larger picture's key, else a picture's hash
     * @param id the picture's hash or the piece's key
     */
    public record Entry(boolean piece, String id, MapPlace place) {}

    private final List<Entry> entries = new ArrayList<>();

    /** Queues a place, unless one near it waits for the same picture already. */
    public void add(Entry entry) {
        for (Entry queued : entries) {
            if (queued.piece() == entry.piece()
                    && queued.id().equals(entry.id())
                    && queued.place().isNear(entry.place())) {
                return;
            }
        }
        entries.add(entry);
        while (entries.size() > MAX) {
            entries.removeFirst();
        }
    }

    /** The places of the next request, oldest first: at most {@link #MAX_PER_REQUEST}; they stay queued. */
    public List<Entry> next() {
        return List.copyOf(entries.subList(0, Math.min(MAX_PER_REQUEST, entries.size())));
    }

    /** Takes places out: sent, or refused for good. */
    public void remove(Collection<Entry> done) {
        entries.removeAll(done);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    /** The body of {@code POST /map-art/seen}: {@code { pictures: [{ hash, seen }], pieces: [{ key, seen }] }}. */
    public static JsonObject toJson(List<Entry> places) {
        JsonArray pictures = new JsonArray();
        JsonArray pieces = new JsonArray();
        for (Entry entry : places) {
            JsonObject json = new JsonObject();
            json.addProperty(entry.piece() ? "key" : "hash", entry.id());
            json.add("seen", entry.place().toJson());
            (entry.piece() ? pieces : pictures).add(json);
        }
        JsonObject body = new JsonObject();
        body.add("pictures", pictures);
        body.add("pieces", pieces);
        return body;
    }
}
