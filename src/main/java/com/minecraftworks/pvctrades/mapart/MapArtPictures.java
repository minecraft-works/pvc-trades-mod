package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntFunction;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import org.jspecify.annotations.Nullable;

/**
 * The pictures of a {@link MapArtCache}: by hash and by map id, with the colours of those not on disk yet. Used on
 * the client thread, through the cache; only {@link #unsaved} is shared with the disk's thread.
 */
final class MapArtPictures {
    private final Map<String, Picture> pictures = new LinkedHashMap<>();
    private final Map<Integer, String> byMapId = new HashMap<>();
    /** Pictures not on disk yet; the disk's thread removes them once written. */
    private final Map<String, byte[]> unsaved = new ConcurrentHashMap<>();
    /**
     * {@link #list} as last made, {@code null} once a picture came or went: every look reads it, and sorting thousands
     * each time was most of a look's work. Only loading makes a forgotten picture, so the states don't change it.
     */
    private @Nullable List<Picture> listed;
    /** The pictures named anew since {@link #takeRenamed}: their names may make larger pictures now. */
    private final Set<String> renamed = new LinkedHashSet<>();

    private final int max;
    private final PlaceQueue places;
    private final MapArtPieces pieces;
    private final MapArtCache.Disk disk;
    private final LongConsumer changed;
    private final LongConsumer sighted;

    /**
     * @param max most pictures kept
     * @param places gets the frame places of sent pictures seen far from where they were reported
     * @param pieces the larger pictures: a picture of one isn't pruned, and one not sent goes with a picture
     * @param changed told of every change but those of a sighting, with the clock
     * @param sighted told of a sighting's changes: a picture's name, place, last sighting or map ids
     */
    MapArtPictures(
            int max,
            PlaceQueue places,
            MapArtPieces pieces,
            MapArtCache.Disk disk,
            LongConsumer changed,
            LongConsumer sighted) {
        this.max = max;
        this.places = places;
        this.pieces = pieces;
        this.disk = disk;
        this.changed = changed;
        this.sighted = sighted;
    }

    /**
     * See {@link MapArtCache#see}.
     *
     * @param offered the listed shop's item a trade window offered a map id as, or {@code null}
     */
    boolean see(MapArtCache.Sighting sighting, byte[] colors, IntFunction<@Nullable Link> offered, long now) {
        String hash = sighting.hash();
        Picture picture = pictures.get(hash);
        boolean added = picture == null;
        if (picture == null) {
            picture = new Picture(hash, sighting.seen(), now);
            pictures.put(hash, picture);
            listed = null;
            unsaved.put(hash, colors.clone());
            changed.accept(now);
        }
        if (picture.state() == Picture.State.FORGOTTEN) {
            return false;
        }
        if (!picture.mapIds().contains(sighting.mapId())) {
            picture.addMapId(sighting.mapId());
            sighted.accept(now);
        }
        byMapId.put(sighting.mapId(), hash);
        if (!sighting.name().isEmpty() && !sighting.name().equals(picture.name())) {
            picture.setName(sighting.name());
            if (!added) {
                // A new one's name comes with it (the caller has it as new)
                renamed.add(hash);
            }
            sighted.accept(now);
        }
        Picture.Kind kind = picture.seen().kind();
        boolean moves = sighting.seen().kind() == Picture.Kind.FRAME
                || (sighting.seen().kind() == Picture.Kind.TRADE && kind != Picture.Kind.FRAME);
        if (!added && moves && !sighting.seen().equals(picture.seen())) {
            picture.setSeen(sighting.seen());
            sighted.accept(now);
        }
        if (now - picture.lastSeen() >= MapArtCache.LAST_SEEN_STEP_MS) {
            picture.setLastSeen(now);
            sighted.accept(now);
        }
        Link exact = offered.apply(sighting.mapId());
        if (exact != null && !exact.equals(picture.link())) {
            link(picture, exact, now);
        }
        MapPlace place = MapPlace.of(sighting.seen());
        if (place != null && picture.isNewPlace(place)) {
            places.add(new PlaceQueue.Entry(false, hash, place));
        }
        if (added) {
            prune();
        }
        return added;
    }

    /** See {@link MapArtCache#takeRenamed}. */
    List<String> takeRenamed() {
        List<String> taken = List.copyOf(renamed);
        renamed.clear();
        return taken;
    }

    /** See {@link MapArtCache#seeUnlocked}. */
    boolean seeUnlocked(MapArtCache.Sighting sighting, byte[] colors, IntFunction<@Nullable Link> offered, long now) {
        String old = byMapId.get(sighting.mapId());
        Picture previous = old == null || old.equals(sighting.hash()) ? null : pictures.get(old);
        if (previous != null && previous.isUnlocked()) {
            replace(previous, sighting.mapId(), now);
        }
        boolean added = see(sighting, colors, offered, now);
        Picture picture = pictures.get(sighting.hash());
        if (added && picture != null) {
            picture.setUnlocked(true);
        }
        return added;
    }

    /** An unlocked map no longer shows this picture: it goes when no other map shows it. */
    private void replace(Picture previous, int mapId, long now) {
        String hash = previous.hash();
        previous.removeMapId(mapId);
        byMapId.remove(mapId, hash);
        if (previous.mapIds().isEmpty()) {
            // Every frame that showed it holds one of its map ids: none is left
            pictures.remove(hash);
            listed = null;
            unsaved.remove(hash);
            pieces.dropNewWith(hash);
            disk.delete(List.of(hash));
        }
        changed.accept(now);
    }

    /** Past the limit, the oldest pictures that are neither linked, sent nor a larger picture's go. */
    private void prune() {
        int over = pictures.size() - max;
        if (over <= 0) {
            return;
        }
        Set<String> inPieces = pieces.hashes();
        List<Picture> oldest = pictures.values().stream()
                .filter(picture -> !picture.isKept() && !inPieces.contains(picture.hash()))
                .sorted(Comparator.comparingLong(Picture::lastSeen))
                .limit(over)
                .toList();
        List<String> gone = new ArrayList<>();
        for (Picture picture : oldest) {
            pictures.remove(picture.hash());
            listed = null;
            unsaved.remove(picture.hash());
            picture.mapIds().forEach(id -> byMapId.remove(id, picture.hash()));
            gone.add(picture.hash());
        }
        disk.delete(gone);
    }

    void link(Picture picture, Link link, long now) {
        picture.setLink(link);
        changed.accept(now);
    }

    /** See {@link MapArtCache#sent(String, Link, Picture.Seen, boolean, long)}. */
    void sent(String hash, @Nullable Link link, Picture.@Nullable Seen seen, boolean published, long now) {
        Picture picture = picture(hash);
        if (picture == null) {
            return;
        }
        picture.sent(link, published, now);
        MapPlace place = seen == null ? null : MapPlace.of(seen);
        if (place != null) {
            picture.reported(place);
        }
        changed.accept(now);
    }

    /** See {@link MapArtCache#markOnSite(MapArtIndex, long)}. */
    void markOnSite(MapArtIndex index, long now) {
        for (Picture picture : pictures.values()) {
            if (picture.state() == Picture.State.FORGOTTEN) {
                continue;
            }
            Link link = picture.link();
            boolean withLink = link != null && index.lists(link, picture.hash());
            if (picture.markOnSite(index.inGallery(picture.hash()), withLink)) {
                changed.accept(now);
            }
        }
    }

    /** A picture that isn't forgotten, or {@code null}. */
    @Nullable Picture picture(String hash) {
        Picture picture = pictures.get(hash);
        return picture == null || picture.state() == Picture.State.FORGOTTEN ? null : picture;
    }

    /** The picture of a map id, when there is one and it isn't forgotten. */
    @Nullable Picture byMapId(int mapId) {
        String hash = byMapId.get(mapId);
        return hash == null ? null : picture(hash);
    }

    boolean isForgotten(String hash) {
        Picture picture = pictures.get(hash);
        return picture != null && picture.state() == Picture.State.FORGOTTEN;
    }

    /** Every picture, forgotten ones included, in the order they came. */
    Collection<Picture> all() {
        return pictures.values();
    }

    /** The pictures, newest first; forgotten ones left out. */
    List<Picture> list() {
        List<Picture> made = listed;
        if (made == null) {
            made = pictures.values().stream()
                    .filter(picture -> picture.state() != Picture.State.FORGOTTEN)
                    .sorted(Comparator.comparingLong(Picture::firstSeen).reversed())
                    .toList();
            listed = made;
        }
        return made;
    }

    byte @Nullable [] unsaved(String hash) {
        return unsaved.get(hash);
    }

    /** Hands the pictures not on disk yet to the disk with the index; each leaves memory once written. */
    void save(Supplier<String> index) {
        disk.save(index, new HashMap<>(unsaved), unsaved::remove);
    }

    /** The website took a frame place of one that isn't forgotten. */
    void reported(String id, MapPlace place) {
        Picture known = picture(id);
        if (known != null) {
            known.reported(place);
        }
    }

    JsonArray toJson() {
        JsonArray list = new JsonArray();
        pictures.values().forEach(picture -> list.add(picture.toJson()));
        return list;
    }

    void load(JsonArray list) {
        for (JsonElement element : list) {
            Picture picture = Picture.fromJson(element);
            if (picture != null) {
                pictures.put(picture.hash(), picture);
                listed = null;
                picture.mapIds().forEach(id -> byMapId.put(id, picture.hash()));
            }
        }
    }
}
