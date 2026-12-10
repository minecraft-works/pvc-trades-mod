package com.minecraftworks.pvctrades.mapart;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.deals.ShopDeals;

/**
 * The map art pictures of one server, on disk ({@code config/pvctrades/map-art/<server>/}): {@code index.json} and
 * {@code pictures/<hash>.bin}, the indices as raw deflate. Read when first used; saved {@link #SAVE_DELAY_MS} after a
 * change, the files written on the {@code io} executor. Used on one thread (the client thread).
 */
public final class MapArtCache {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Most pictures kept; past it the oldest that are neither linked nor sent go. */
    public static final int MAX_PICTURES = 5_000;
    /** Most map ids remembered from trade windows. */
    static final int MAX_OFFERED = 20_000;
    /** A change is saved this long after it, with those that follow. */
    public static final long SAVE_DELAY_MS = 10_000;
    /** A picture's last sighting is updated at most this often, so a wall in view doesn't change the index. */
    static final long LAST_SEEN_STEP_MS = 60_000;

    private static final int VERSION = 1;
    private static final String INDEX = "index.json";
    private static final String PICTURES = "pictures";

    /**
     * A map seen in the game.
     *
     * @param hash the picture's {@link MapColors#hash}
     * @param mapId the map id
     * @param name the item's custom name, empty for none
     * @param seen where
     */
    public record Sighting(String hash, int mapId, String name, Picture.Seen seen) {}

    private final Path folder;
    private final Executor io;
    private final int maxPictures;
    private final Map<String, Picture> pictures = new LinkedHashMap<>();
    private final Map<Integer, String> byMapId = new HashMap<>();
    /** Map id → the listed shop's item a trade window offered it as. */
    private final Map<Integer, Link> offered = new LinkedHashMap<>();
    /** Pictures not on disk yet; the io executor removes them once written. */
    private final Map<String, byte[]> unsaved = new ConcurrentHashMap<>();

    private long galleryOpened;
    private long revision;
    private boolean loaded;
    private boolean dirty;
    private long changedAt;

    /**
     * @param folder this server's folder
     * @param io runs the file writes, in order
     */
    public MapArtCache(Path folder, Executor io) {
        this(folder, io, MAX_PICTURES);
    }

    MapArtCache(Path folder, Executor io, int maxPictures) {
        this.folder = folder;
        this.io = io;
        this.maxPictures = maxPictures;
    }

    /** A server's folder name: its address in lowercase, other characters than letters, digits, dot and dash as "_". */
    public static String folderName(String server) {
        String name = server.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9.-]", "_");
        name = name.replaceAll("^\\.+", "");
        return name.isEmpty() ? "server" : name;
    }

    /**
     * Keeps a picture the game showed.
     *
     * @param colors its 16,384 indices (copied when new)
     * @param now the clock, in milliseconds
     * @return whether the cache didn't have it
     */
    public boolean see(Sighting sighting, byte[] colors, long now) {
        load();
        String hash = sighting.hash();
        Picture picture = pictures.get(hash);
        boolean added = picture == null;
        if (picture == null) {
            picture = new Picture(hash, sighting.seen(), now);
            pictures.put(hash, picture);
            unsaved.put(hash, colors.clone());
            changed(now);
        }
        if (picture.state() == Picture.State.FORGOTTEN) {
            return false;
        }
        if (!picture.mapIds().contains(sighting.mapId())) {
            picture.addMapId(sighting.mapId());
            changed(now);
        }
        byMapId.put(sighting.mapId(), hash);
        if (!sighting.name().isEmpty() && !sighting.name().equals(picture.name())) {
            picture.setName(sighting.name());
            changed(now);
        }
        Picture.Kind kind = picture.seen().kind();
        boolean moves = sighting.seen().kind() == Picture.Kind.FRAME
                || (sighting.seen().kind() == Picture.Kind.TRADE && kind != Picture.Kind.FRAME);
        if (!added && moves && !sighting.seen().equals(picture.seen())) {
            picture.setSeen(sighting.seen());
            changed(now);
        }
        if (now - picture.lastSeen() >= LAST_SEEN_STEP_MS) {
            picture.setLastSeen(now);
            changed(now);
        }
        Link exact = offered.get(sighting.mapId());
        if (exact != null && !exact.equals(picture.link())) {
            link(picture, exact, now);
        }
        Integer part = exact == null ? null : exact.part();
        Integer parts = exact == null ? null : exact.parts();
        if (exact != null && exact.isBundle() && part != null && parts != null && picture.bundle() == null) {
            picture.setBundle(new Picture.Bundle(exact.type(), exact.name(), part, parts));
            changed(now);
        }
        if (added) {
            prune();
        }
        return added;
    }

    /**
     * A trade window offered a map: as a listed shop's item, and maybe in a bundle.
     *
     * @param link the listed shop's item, {@code null} at a shop the shop deals don't list
     * @param bundle the bundle that holds it, or {@code null}
     */
    public void offer(int mapId, @Nullable Link link, Picture.@Nullable Bundle bundle, long now) {
        load();
        if (link != null && !link.equals(offered.get(mapId))) {
            offered.remove(mapId);
            offered.put(mapId, link);
            while (offered.size() > MAX_OFFERED) {
                offered.remove(offered.keySet().iterator().next());
            }
            changed(now);
        }
        Picture picture = byMapId(mapId);
        if (picture == null) {
            return;
        }
        if (link != null && !link.equals(picture.link())) {
            link(picture, link, now);
        }
        if (bundle != null && !bundle.equals(picture.bundle())) {
            picture.setBundle(bundle);
            changed(now);
        }
    }

    /** Links a picture as the player chose, or unlinks it ({@code null}). */
    public void link(String hash, @Nullable Link link, long now) {
        Picture picture = picture(hash);
        if (picture != null) {
            link(picture, link, now);
        }
    }

    /**
     * Links the named pictures that have no better link to the filled map of that name a listed shop near
     * where they were seen sells ({@link MapArtLinker#byName}).
     *
     * @return the pictures it linked
     */
    public List<Picture> linkByName(List<ShopDeals.Shop> shops, long now) {
        load();
        return linkPicturesByName(shops, pictures.values(), now);
    }

    /** {@link #linkByName(List, long)} for some pictures only, e.g. those that just came. */
    public List<Picture> linkByName(List<ShopDeals.Shop> shops, Collection<String> hashes, long now) {
        List<Picture> some = new ArrayList<>();
        for (String hash : hashes) {
            Picture picture = picture(hash);
            if (picture != null) {
                some.add(picture);
            }
        }
        return linkPicturesByName(shops, some, now);
    }

    private List<Picture> linkPicturesByName(List<ShopDeals.Shop> shops, Collection<Picture> candidates, long now) {
        List<Picture> linked = new ArrayList<>();
        if (shops.isEmpty()) {
            return linked;
        }
        for (Picture picture : candidates) {
            Link current = picture.link();
            if (picture.state() == Picture.State.FORGOTTEN
                    || (current != null && current.source() != Link.Source.NAME)) {
                continue;
            }
            Link link = MapArtLinker.byName(shops, picture.seen().place(), picture.name());
            if (link != null && !link.equals(current)) {
                link(picture, link, now);
                linked.add(picture);
            }
        }
        return linked;
    }

    /** Removes a picture: its file goes, and it is not collected or told about again. */
    public void forget(String hash, long now) {
        Picture picture = picture(hash);
        if (picture == null) {
            return;
        }
        picture.forget();
        unsaved.remove(hash);
        Path file = file(hash);
        io.execute(() -> delete(file));
        changed(now);
    }

    /**
     * The website took a picture for its link.
     *
     * @param link the link it was sent for: a picture linked elsewhere since is left as it is
     * @param published true when published (204), false when it waits for review (202)
     */
    public void sent(String hash, Link link, boolean published, long now) {
        Picture picture = picture(hash);
        Link current = picture == null ? null : picture.link();
        if (picture == null || current == null || !current.sameItem(link)) {
            return;
        }
        picture.setState(published ? Picture.State.SENT : Picture.State.PENDING);
        changed(now);
    }

    /**
     * Marks the pictures the website shows for their linked item as on the website, and those it no longer
     * shows as linked again.
     */
    public void markOnSite(MapArtIndex index, long now) {
        load();
        for (Picture picture : pictures.values()) {
            Link link = picture.link();
            if (link == null || picture.state() == Picture.State.FORGOTTEN) {
                continue;
            }
            boolean listed = index.lists(link, picture.hash());
            if (listed && picture.state() != Picture.State.ON_SITE) {
                picture.setState(Picture.State.ON_SITE);
                changed(now);
            } else if (!listed && picture.state() == Picture.State.ON_SITE) {
                picture.setState(Picture.State.LINKED);
                changed(now);
            }
        }
    }

    /** A picture that isn't forgotten, or {@code null}. */
    public @Nullable Picture picture(String hash) {
        load();
        Picture picture = pictures.get(hash);
        return picture == null || picture.state() == Picture.State.FORGOTTEN ? null : picture;
    }

    /** The picture of a map id, when the cache has it and it isn't forgotten. */
    public @Nullable Picture byMapId(int mapId) {
        load();
        String hash = byMapId.get(mapId);
        return hash == null ? null : picture(hash);
    }

    /** Whether a picture was forgotten: it isn't collected again. */
    public boolean isForgotten(String hash) {
        load();
        Picture picture = pictures.get(hash);
        return picture != null && picture.state() == Picture.State.FORGOTTEN;
    }

    /** The pictures, newest first; forgotten ones left out. */
    public List<Picture> pictures() {
        load();
        return pictures.values().stream()
                .filter(picture -> picture.state() != Picture.State.FORGOTTEN)
                .sorted(Comparator.comparingLong(Picture::firstSeen).reversed())
                .toList();
    }

    /** Every link the cache knows (pictures' and trade windows'), e.g. for the bundles' sizes. */
    public List<Link> links() {
        load();
        List<Link> links = new ArrayList<>(offered.values());
        for (Picture picture : pictures.values()) {
            Link link = picture.link();
            if (link != null) {
                links.add(link);
            }
        }
        return links;
    }

    /** The listed shop's item a trade window offered a map id as, or {@code null}. */
    public @Nullable Link offered(int mapId) {
        load();
        return offered.get(mapId);
    }

    /** A picture's indices, from memory or its file; {@code null} when it can't be read. */
    public byte @Nullable [] colors(String hash) {
        byte[] colors = unsaved.get(hash);
        if (colors != null) {
            return colors.clone();
        }
        try {
            return MapColors.inflate(Files.readAllBytes(file(hash)));
        } catch (IOException | IllegalArgumentException e) {
            LOG.debug("Map art picture {} not read: {}", hash, e.toString());
            return null;
        }
    }

    /**
     * The gallery opens: what came since it last opened is new.
     *
     * @return when it last opened (0 never)
     */
    public long openGallery(long now) {
        load();
        long previous = galleryOpened;
        galleryOpened = now;
        changed(now);
        return previous;
    }

    /** Saves when a change is {@link #SAVE_DELAY_MS} old. */
    public void saveIfDue(long now) {
        if (dirty && now - changedAt >= SAVE_DELAY_MS) {
            save();
        }
    }

    /** Writes the index and the new pictures' files (on the io executor). */
    public void save() {
        if (!dirty) {
            return;
        }
        dirty = false;
        String index = toJson().toString();
        Map<String, byte[]> written = new HashMap<>(unsaved);
        io.execute(() -> write(index, written));
    }

    private void write(String index, Map<String, byte[]> written) {
        try {
            Files.createDirectories(folder.resolve(PICTURES));
            for (Map.Entry<String, byte[]> picture : written.entrySet()) {
                Files.write(file(picture.getKey()), MapColors.deflate(picture.getValue()));
                unsaved.remove(picture.getKey(), picture.getValue());
            }
            Path temporary = folder.resolve(INDEX + ".tmp");
            Files.writeString(temporary, index, StandardCharsets.UTF_8);
            Files.move(temporary, folder.resolve(INDEX), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.warn("Could not save the map art pictures in {}", folder, e);
        }
    }

    private JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("v", VERSION);
        json.addProperty("galleryOpened", galleryOpened);
        JsonArray list = new JsonArray();
        pictures.values().forEach(picture -> list.add(picture.toJson()));
        json.add("pictures", list);
        JsonArray maps = new JsonArray();
        for (Map.Entry<Integer, Link> entry : offered.entrySet()) {
            JsonObject map = entry.getValue().toJson();
            map.addProperty("id", entry.getKey());
            maps.add(map);
        }
        json.add("offered", maps);
        return json;
    }

    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path index = folder.resolve(INDEX);
        if (!Files.exists(index)) {
            return;
        }
        try {
            JsonObject json = JsonParser.parseString(Files.readString(index, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            if (json.get("v").getAsInt() != VERSION) {
                LOG.warn("Map art index {} is of another version: starting afresh", index);
                return;
            }
            galleryOpened =
                    json.has("galleryOpened") ? json.get("galleryOpened").getAsLong() : 0;
            for (JsonElement element : json.getAsJsonArray("pictures")) {
                Picture picture = Picture.fromJson(element);
                if (picture != null) {
                    pictures.put(picture.hash(), picture);
                    picture.mapIds().forEach(id -> byMapId.put(id, picture.hash()));
                }
            }
            JsonArray maps = json.getAsJsonArray("offered");
            if (maps != null) {
                for (JsonElement element : maps) {
                    Link link = Link.fromJson(element);
                    if (link != null) {
                        offered.put(element.getAsJsonObject().get("id").getAsInt(), link);
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Could not read the map art index {}: starting afresh", index, e);
        }
    }

    private void link(Picture picture, @Nullable Link link, long now) {
        picture.setLink(link);
        changed(now);
    }

    /** Past the limit, the oldest pictures that are neither linked nor sent go. */
    private void prune() {
        int over = pictures.size() - maxPictures;
        if (over <= 0) {
            return;
        }
        List<Picture> oldest = pictures.values().stream()
                .filter(picture -> !picture.isKept())
                .sorted(Comparator.comparingLong(Picture::lastSeen))
                .limit(over)
                .toList();
        List<Path> files = new ArrayList<>();
        for (Picture picture : oldest) {
            pictures.remove(picture.hash());
            unsaved.remove(picture.hash());
            picture.mapIds().forEach(id -> byMapId.remove(id, picture.hash()));
            files.add(file(picture.hash()));
        }
        io.execute(() -> files.forEach(MapArtCache::delete));
    }

    private void changed(long now) {
        revision++;
        if (!dirty) {
            changedAt = now;
        }
        dirty = true;
    }

    /** Counts the changes: a different number means something changed since. */
    public long revision() {
        return revision;
    }

    private Path file(String hash) {
        return folder.resolve(PICTURES).resolve(hash + ".bin");
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOG.debug("Could not delete {}: {}", file, e.toString());
        }
    }

    /** How many pictures it holds, forgotten ones included (for tests). */
    int size() {
        load();
        return pictures.size();
    }
}
