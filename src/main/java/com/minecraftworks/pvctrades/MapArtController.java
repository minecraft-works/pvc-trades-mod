package com.minecraftworks.pvctrades;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.FrameMemory;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtIndex;
import com.minecraftworks.pvctrades.mapart.MapArtIndexFetcher;
import com.minecraftworks.pvctrades.mapart.MapArtLinker;
import com.minecraftworks.pvctrades.mapart.MapArtNotice;
import com.minecraftworks.pvctrades.mapart.MapArtSendQueue;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.NamePieces;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.mapart.PieceDetector;
import com.minecraftworks.pvctrades.mapart.PlaceQueue;
import com.minecraftworks.pvctrades.mapart.RequestPacer;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Collects the map art pictures the server sends (ADR-049 in the web repository): once a second on the trade
 * server it looks at the filled maps in the inventory, in item frames and in an open trade window, keeps the
 * pictures in a cache per server, links them to the listed shops' items, says when new ones came, and sends
 * one to the website when the player asks. Used on the client thread.
 */
public final class MapArtController {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    /** Ticks between looks at the maps around the player: once a second. */
    private static final int SCAN_TICKS = 20;
    /** The website's index is edge-cached this long: asking more often gains nothing. */
    static final long INDEX_REFRESH_MS = 5 * 60 * 1000;
    /** Frame places go to the website at most this often. */
    static final long PLACES_EVERY_MS = 60 * 1000;

    private static final int BAD_REQUEST = 400;
    /** Walls are looked for among the frames remembered this close to the player (blocks, on each axis). */
    static final double WALL_RADIUS = 96;
    /** A remembered frame this close to the player that the client doesn't show is gone. */
    static final double GONE_RADIUS = 24;
    /** Walls are looked for at least this often (ticks), in case a picture was forgotten. */
    private static final int WALLS_EVERY_TICKS = 200;

    private static final int CHUNK_SHIFT = 4;
    private static final int RGB = 0xFFFFFF;
    private static final int TOO_MANY = 429;
    /** How long leaving the game waits for the cache's files to be written. */
    private static final long FLUSH_SECONDS = 5;

    private static final int WINDOW_HEIGHT = 166;
    private static final int BUTTON_WIDTH = 150;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 4;

    /** The trade window open now, and where its shopkeeper stands. */
    private static final class TradeWindow {
        final MerchantScreen screen;
        final Position shopkeeper;

        @Nullable Button button;

        TradeWindow(MerchantScreen screen, Position shopkeeper) {
            this.screen = screen;
            this.shopkeeper = shopkeeper;
        }
    }

    private final ModConfig config;
    private final SyncController sync;
    private final DealsController deals;
    private final Consumer<String> say;
    private final String userAgent;
    private final LongSupplier clock;
    private final Path folder;
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "PVC Trades map art");
        thread.setDaemon(true);
        return thread;
    });
    private final MapArtNotice notice = new MapArtNotice();
    /** This session's hashes of locked maps by map id: a locked map never changes. */
    private final Map<Integer, String> hashes = new HashMap<>();

    private @Nullable MapArtCache cache;
    private @Nullable String cacheServer;
    private @Nullable TradeWindow window;
    private final RequestPacer pacer = new RequestPacer();
    private @Nullable MapArtSendQueue queue;
    private final PieceDetector detector = new PieceDetector(MapArtController::rgb, hash -> {
        MapArtCache current = cache;
        return current == null ? null : current.colors(hash);
    });
    /** The frame memory's revision the walls were last found at. */
    private long wallsRevision = -1;
    /** Whether the cache's larger pictures were checked against the seam rules since it was loaded. */
    private boolean piecesChecked;

    private @Nullable SyncApi syncApi;
    private @Nullable String syncApiUrl;
    private long lastPlacesSent = Long.MIN_VALUE;
    private boolean sendingPlaces;
    /** The website's index, once fetched. */
    private @Nullable MapArtIndex index;

    private @Nullable MapArtIndexFetcher fetcher;
    private @Nullable String fetcherUrl;
    private boolean fetching;
    private long lastIndexFetch = Long.MIN_VALUE;
    /** The shop deals snapshot the names were last linked with. */
    private long linkedAt = -1;

    private long markedRevision = -1;
    private boolean galleryOpen;
    private int ticks;

    /**
     * @param folder where the caches go: {@code config/pvctrades/map-art}
     * @param say shows a line in the chat
     */
    public MapArtController(
            ModConfig config,
            SyncController sync,
            DealsController deals,
            Consumer<String> say,
            String userAgent,
            LongSupplier clock,
            Path folder) {
        this.config = config;
        this.sync = sync;
        this.deals = deals;
        this.say = say;
        this.userAgent = userAgent;
        this.clock = clock;
        this.folder = folder;
    }

    /** Looks at the maps around the player once a second, while on the trade server. */
    public void tick(Minecraft client) {
        ClientLevel level = client.level;
        LocalPlayer player = client.player;
        if (!sync.isInTradeWorld() || level == null || player == null) {
            return;
        }
        MapArtCache current = cache(client);
        long now = clock.getAsLong();
        MapArtSendQueue sending = queue;
        if (sending != null) {
            sending.tick(now, api());
        }
        if (++ticks % SCAN_TICKS != 0) {
            return;
        }
        List<PieceDetector.Frame> waiting = new ArrayList<>();
        List<String> added = scan(client, level, player, current, waiting, now);
        notice.arrived(added, now);
        List<String> pieces = new ArrayList<>(findWalls(current, PvcTradesClient.world(level), player, waiting, now));
        if (!added.isEmpty()) {
            pieces.addAll(namePieces(current, now));
        }
        notice.arrivedPieces(pieces, now);
        ShopDeals document = deals.deals();
        if (document.at() != linkedAt) {
            linkedAt = document.at();
            current.linkByName(document.shops(), now);
        } else if (!added.isEmpty()) {
            current.linkByName(document.shops(), added, now);
        }
        if (galleryOpen || notice.isWaiting()) {
            fetchIndex(now);
        }
        // Only with a fetched index: the empty one before it would take every picture off the website
        MapArtIndex known = index;
        if (known != null && current.revision() != markedRevision) {
            current.markOnSite(known, now);
            markedRevision = current.revision();
        }
        tell(current, now);
        updateButton(current);
        reportPlaces(current, now);
        current.saveIfDue(now);
    }

    /**
     * Sends the frame places of sent pictures and pieces seen far from where they were reported
     * ({@code POST /map-art/seen}): at most once a minute, a request at a time, only on the trade server with a paired
     * game. Kept for the next try after a failure or 429; dropped when the Worker refuses them (400).
     */
    private void reportPlaces(MapArtCache current, long now) {
        String token = config.pairedToken();
        if (sendingPlaces
                || token == null
                || !sync.isActive()
                || !pacer.ready(now)
                || (lastPlacesSent != Long.MIN_VALUE && now - lastPlacesSent < PLACES_EVERY_MS)) {
            return;
        }
        List<PlaceQueue.Entry> batch = current.placesDue();
        if (batch.isEmpty()) {
            return;
        }
        lastPlacesSent = now;
        sendingPlaces = true;
        pacer.used(now);
        CompletableFuture<?> unused = syncApi()
                .reportMapArtSeen(token, PlaceQueue.toJson(batch))
                .whenCompleteAsync(
                        (published, error) -> {
                            sendingPlaces = false;
                            if (error == null) {
                                current.placesReported(batch, clock.getAsLong());
                            } else if (SyncApi.cause(error) instanceof SyncApi.SyncApiException refused
                                    && refused.status() == BAD_REQUEST) {
                                LOG.warn(
                                        "The sync server refused {} map art places: {}",
                                        batch.size(),
                                        refused.getMessage());
                                current.placesDropped(batch);
                            } else {
                                if (SyncApi.cause(error) instanceof SyncApi.SyncApiException refused
                                        && refused.status() == TOO_MANY) {
                                    pacer.tooMany(clock.getAsLong());
                                }
                                LOG.debug("Map art places not sent, kept for later: {}", error.toString());
                            }
                        },
                        Minecraft.getInstance());
    }

    /** The player left the server: the cache is saved and let go. */
    public void left() {
        MapArtCache current = cache;
        if (current != null) {
            current.save();
        }
        cache = null;
        cacheServer = null;
        window = null;
        MapArtSendQueue running = queue;
        if (running != null) {
            running.cancel();
        }
        queue = null;
        hashes.clear();
        notice.clear();
        galleryOpen = false;
    }

    /** The game closes: saves and waits a moment for the files. */
    public void stop() {
        left();
        try {
            io.submit(() -> {}).get(FLUSH_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            LOG.warn("Map art pictures may not all be saved", e);
        }
        io.shutdown();
    }

    /**
     * A trade window opened, of the shopkeeper at a place: its offers are looked at with the rest, and a listed
     * shop that sells map art gets the "Map art" button.
     */
    public void tradeWindowOpened(MerchantScreen screen, Position shopkeeper) {
        TradeWindow opened = new TradeWindow(screen, shopkeeper);
        window = opened;
        // Offers arrive after the window opens: the button comes once they are in
        ScreenEvents.afterTick(screen).register(ticked -> {
            MapArtCache current = cache;
            if (current != null && window == opened) {
                updateButton(current);
            }
        });
    }

    /** The cache of the server the player is on; {@code null} when not on the trade server. */
    public @Nullable MapArtCache cache() {
        Minecraft client = Minecraft.getInstance();
        return sync.isInTradeWorld() && client.level != null ? cache(client) : null;
    }

    /** The shop deals the links are shown with. */
    public ShopDeals deals() {
        return deals.deals();
    }

    /** Whether a picture can be sent: on the trade server with a paired game. */
    public boolean canSend() {
        return sync.isActive() && config.pairedToken() != null;
    }

    /** The gallery opened or closed: while it is open, the website's index is kept fresh. */
    void galleryShown(boolean shown) {
        galleryOpen = shown;
    }

    /**
     * Opens the gallery.
     *
     * @param shop only the pictures of the listed shop at this place, or {@code null} for all
     */
    public void openGallery(Minecraft client, @Nullable Position shop) {
        MapArtCache current = cache();
        if (current == null) {
            say.accept("Map art pictures are collected on " + String.join(" or ", config.servers) + ".");
            return;
        }
        client.setScreen(new MapArtScreen(this, current, shop));
    }

    /**
     * Adds pictures and larger pictures to the website: they join the send queue (or start a run), which sends one
     * request every few seconds, keeps going when the gallery closes and says once in the chat how it went. A picture
     * goes with the link it has; a larger picture after its maps.
     *
     * @param hashes pictures' hashes
     * @param keys larger pictures' keys
     * @return how many joined the queue
     */
    public int add(Collection<String> hashes, Collection<String> keys) {
        MapArtSendQueue current = queue;
        if (current == null || !canSend()) {
            say.accept("Map art can be added on " + String.join(" or ", config.servers) + " with a paired game.");
            return 0;
        }
        return current.add(hashes, keys);
    }

    /** Whether a run of adding goes. */
    public boolean isAdding() {
        MapArtSendQueue current = queue;
        return current != null && current.isRunning();
    }

    /** How the run goes, e.g. "Adding 7 of 40…"; {@code null} when none goes. */
    public @Nullable String progress() {
        MapArtSendQueue current = queue;
        return current != null && current.isRunning() ? current.progress(clock.getAsLong()) : null;
    }

    /** Whether a picture's hash or a piece's key waits to be added or is being added. */
    public boolean isQueued(String id) {
        MapArtSendQueue current = queue;
        return current != null && current.isQueued(id);
    }

    /** Why a picture or piece could not be added, {@code null} when it didn't fail. */
    public @Nullable String failure(String id) {
        MapArtSendQueue current = queue;
        return current == null ? null : current.failure(id);
    }

    /** Stops the run after the request on its way; the rest stay not sent. */
    public void cancelAdding() {
        MapArtSendQueue current = queue;
        if (current != null) {
            current.cancel();
        }
    }

    /** The Worker's map art requests with this game's token; {@code null} while it can't send. */
    private MapArtSendQueue.@Nullable Api api() {
        String token = config.pairedToken();
        if (token == null || !sync.isActive()) {
            return null;
        }
        return new MapArtSendQueue.Api() {
            @Override
            public CompletableFuture<Boolean> picture(JsonObject body) {
                return syncApi().reportMapArt(token, body);
            }

            @Override
            public CompletableFuture<Boolean> piece(JsonObject body) {
                return syncApi().reportMapArtPiece(token, body);
            }
        };
    }

    private SyncApi syncApi() {
        SyncApi current = syncApi;
        if (current == null || !config.syncUrl.equals(syncApiUrl)) {
            current = new SyncApi(URI.create(config.syncUrl), userAgent);
            syncApi = current;
            syncApiUrl = config.syncUrl;
        }
        return current;
    }
    /** Links a picture as the player chose; the website's index is checked for it at the next look. */
    public void link(Picture picture, @Nullable Link link) {
        MapArtCache current = cache;
        if (current != null) {
            current.link(picture.hash(), link, clock.getAsLong());
        }
    }

    private MapArtCache cache(Minecraft client) {
        ServerData server = client.getCurrentServer();
        String name = server == null || client.isSingleplayer() ? "singleplayer" : server.ip;
        MapArtCache current = cache;
        if (current == null || !name.equals(cacheServer)) {
            if (current != null) {
                current.save();
            }
            hashes.clear();
            current = new MapArtCache(folder.resolve(MapArtCache.folderName(name)), io);
            cache = current;
            cacheServer = name;
            markedRevision = -1;
            linkedAt = -1;
            wallsRevision = -1;
            piecesChecked = false;
            MapArtSendQueue previous = queue;
            if (previous != null) {
                previous.cancel();
            }
            queue = new MapArtSendQueue(current, pacer, Minecraft.getInstance(), result -> say.accept(result.text()));
        }
        return current;
    }

    /**
     * The filled maps the client can see: the inventory, item frames, the open trade window's offers.
     *
     * @param waiting gets the item frames whose map's picture hasn't come yet (and isn't remembered): their walls
     *     wait for them
     */
    private List<String> scan(
            Minecraft client,
            ClientLevel level,
            LocalPlayer player,
            MapArtCache cache,
            List<PieceDetector.Frame> waiting,
            long now) {
        List<String> added = new ArrayList<>();
        Set<String> framesSeen = new HashSet<>();
        String world = PvcTradesClient.world(level);
        BlockPos at = player.blockPosition();
        Inventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            see(level, cache, inventory.getItem(slot), seen(Picture.Kind.INVENTORY, at, world), false, now, added);
        }
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof ItemFrame frame) {
                ItemStack item = frame.getItem();
                BlockPos block = frame.blockPosition();
                String hash = see(level, cache, item, seen(Picture.Kind.FRAME, block, world), false, now, added);
                MapId id = item.is(Items.FILLED_MAP) ? item.get(DataComponents.MAP_ID) : null;
                String facing = frame.getDirection().getSerializedName();
                framesSeen.add(block.getX() + "/" + block.getY() + "/" + block.getZ() + "/" + facing);
                if (hash != null && id != null) {
                    cache.rememberFrame(
                            new FrameMemory.Frame(
                                    world,
                                    block.getX(),
                                    block.getY(),
                                    block.getZ(),
                                    facing,
                                    frame.getRotation(),
                                    hash,
                                    id.id(),
                                    name(item),
                                    now),
                            now);
                } else if (id != null && level.getMapData(id) == null) {
                    if (!cache.frames().has(world, block.getX(), block.getY(), block.getZ(), facing)) {
                        waiting.add(new PieceDetector.Frame(
                                block.getX(),
                                block.getY(),
                                block.getZ(),
                                facing,
                                null,
                                true,
                                frame.getRotation(),
                                name(item),
                                id.id()));
                    }
                } else {
                    // Empty, another item, or a map that isn't locked
                    cache.forgetFrame(world, block.getX(), block.getY(), block.getZ(), facing, now);
                }
            }
        }
        forgetGoneFrames(level, player, cache, world, framesSeen, now);
        TradeWindow open = window;
        if (open != null && Objects.equals(client.screen, open.screen)) {
            scanOffers(level, cache, open, seen(Picture.Kind.TRADE, at, world), now, added);
        }
        return added;
    }

    /**
     * Forgets the remembered frames close to the player, in loaded chunks, where no frame hangs now: the client sees
     * every frame that close (the server sends entities within 32 blocks at least).
     */
    private static void forgetGoneFrames(
            ClientLevel level, LocalPlayer player, MapArtCache cache, String world, Set<String> seen, long now) {
        for (FrameMemory.Frame frame :
                cache.frames().near(world, player.getX(), player.getY(), player.getZ(), GONE_RADIUS)) {
            if (level.hasChunk(frame.x() >> CHUNK_SHIFT, frame.z() >> CHUNK_SHIFT)
                    && !seen.contains(frame.x() + "/" + frame.y() + "/" + frame.z() + "/" + frame.facing())) {
                cache.forgetFrame(world, frame.x(), frame.y(), frame.z(), frame.facing(), now);
            }
        }
    }

    /**
     * Finds the walls of maps around the player, from the frames remembered (seen in this look or earlier ones) and
     * those whose picture is still coming, and keeps the new ones; only when the frames changed, or now and then.
     *
     * @return the keys of the larger pictures new to the cache
     */
    private List<String> findWalls(
            MapArtCache cache, String world, LocalPlayer player, List<PieceDetector.Frame> waiting, long now) {
        if (!piecesChecked) {
            piecesChecked = true;
            int dropped = cache.dropPieces(
                    piece -> piece.source() == Piece.Source.FRAME && !holdsTogether(cache, piece.layout()), now);
            dropped += cache.dropSubPieces(now);
            if (dropped > 0) {
                LOG.info("Dropped {} larger map art pictures whose maps don't go together", dropped);
            }
            // The pictures collected before: their names may make larger pictures (no notice for those)
            namePieces(cache, now);
        }
        long revision = cache.frames().revision();
        if (revision == wallsRevision && waiting.isEmpty() && ticks % WALLS_EVERY_TICKS != 0) {
            return List.of();
        }
        wallsRevision = revision;
        List<PieceDetector.Frame> frames = new ArrayList<>(waiting);
        for (FrameMemory.Frame frame :
                cache.frames().near(world, player.getX(), player.getY(), player.getZ(), WALL_RADIUS)) {
            PieceDetector.Frame known = frame.toDetector();
            String hash = known.hash();
            frames.add(hash != null && cache.isForgotten(hash) ? withoutMap(known) : known);
        }
        List<String> walls = new ArrayList<>();
        for (PieceDetector.Found found : detector.find(frames)) {
            if (cache.seePiece(found, world, now)) {
                walls.add(found.layout().key());
            }
        }
        return walls;
    }

    /**
     * Keeps the larger pictures the collected pictures' names make ("Napoleon 1_0", "BIF Logo TR").
     *
     * @return the keys of those new to the cache
     */
    private List<String> namePieces(MapArtCache cache, long now) {
        List<String> made = new ArrayList<>();
        for (NamePieces.Found found : NamePieces.find(cache.pictures(), detector)) {
            if (cache.seeNamePiece(found, now)) {
                made.add(found.layout().key());
            }
        }
        return made;
    }

    private boolean holdsTogether(MapArtCache cache, Piece.Layout layout) {
        return detector.holdsTogether(
                layout,
                hash -> {
                    Picture picture = cache.picture(hash);
                    return picture == null ? null : picture.mapId();
                },
                hash -> {
                    Picture picture = cache.picture(hash);
                    return picture == null ? "" : picture.name();
                });
    }

    /** A frame whose picture was forgotten: no map, for the walls. */
    private static PieceDetector.Frame withoutMap(PieceDetector.Frame frame) {
        return new PieceDetector.Frame(
                frame.x(),
                frame.y(),
                frame.z(),
                frame.facing(),
                null,
                false,
                frame.rotation(),
                frame.name(),
                frame.mapId());
    }

    /** The game's map colour of an index, as RGB. */
    private static int rgb(int index) {
        return index < MapColors.PALETTE_SIZE ? MapColor.getColorFromPackedId(index) & RGB : 0;
    }

    private void scanOffers(
            ClientLevel level, MapArtCache cache, TradeWindow open, Picture.Seen seen, long now, List<String> added) {
        List<ShopDeals.Shop> shops = deals.deals().shops();
        for (MerchantOffer offer : open.screen.getMenu().getOffers()) {
            ItemStack result = offer.getResult();
            String name = name(result);
            if (result.is(Items.FILLED_MAP)) {
                MapId id = result.get(DataComponents.MAP_ID);
                if (id != null) {
                    Link link = MapArtLinker.exact(shops, open.shopkeeper, Link.FILLED_MAP, name, null, null);
                    cache.offer(id.id(), link, null, now);
                    see(level, cache, result, seen, true, now, added);
                }
                continue;
            }
            List<ItemStack> maps = bundled(result);
            String type = itemType(result);
            for (int part = 0; part < maps.size(); part++) {
                ItemStack map = maps.get(part);
                MapId id = map.get(DataComponents.MAP_ID);
                if (id == null) {
                    continue;
                }
                Link link = MapArtLinker.exact(shops, open.shopkeeper, type, name, part, maps.size());
                cache.offer(id.id(), link, new Picture.Bundle(type, name, part, maps.size()), now);
                see(level, cache, map, seen, true, now, added);
            }
        }
    }

    /** Keeps a filled map's picture: a locked one, or any a trade window offers; its hash, {@code null} for none. */
    private @Nullable String see(
            ClientLevel level,
            MapArtCache cache,
            ItemStack stack,
            Picture.Seen seen,
            boolean offered,
            long now,
            List<String> added) {
        if (!stack.is(Items.FILLED_MAP)) {
            return null;
        }
        MapId id = stack.get(DataComponents.MAP_ID);
        MapItemSavedData data = id == null ? null : level.getMapData(id);
        if (id == null || data == null || !(data.locked || offered)) {
            return null;
        }
        String hash = data.locked ? hashes.get(id.id()) : null;
        byte[] colors = data.colors;
        if (hash == null) {
            if (!MapColors.isPicture(colors)) {
                return null;
            }
            hash = MapColors.hash(colors);
            if (data.locked) {
                hashes.put(id.id(), hash);
            }
        }
        if (cache.see(new MapArtCache.Sighting(hash, id.id(), name(stack), seen), colors, now)) {
            added.add(hash);
        }
        return hash;
    }

    /** The filled maps in a bundle of any colour ({@code BUNDLE}, {@code RED_BUNDLE}…), in its order. */
    private static List<ItemStack> bundled(ItemStack stack) {
        BundleContents contents = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (contents == null || !Link.isBundleType(itemType(stack))) {
            return List.of();
        }
        return contents.itemCopyStream()
                .filter(item -> item.is(Items.FILLED_MAP))
                .toList();
    }

    /** The map offers of the open trade window, and how many of them the cache has the pictures of. */
    private record Coverage(int had, int offers) {}

    private Coverage coverage(MapArtCache cache, MerchantScreen screen) {
        int offers = 0;
        int had = 0;
        for (MerchantOffer offer : screen.getMenu().getOffers()) {
            ItemStack result = offer.getResult();
            List<ItemStack> maps = result.is(Items.FILLED_MAP) ? List.of(result) : bundled(result);
            if (maps.isEmpty()) {
                continue;
            }
            offers++;
            boolean all = true;
            for (ItemStack map : maps) {
                MapId id = map.get(DataComponents.MAP_ID);
                all &= id != null && cache.byMapId(id.id()) != null;
            }
            if (all) {
                had++;
            }
        }
        return new Coverage(had, offers);
    }

    /** The "Map art (3 of 5)" button of a listed shop's trade window that sells map art. */
    private void updateButton(MapArtCache cache) {
        TradeWindow open = window;
        Minecraft client = Minecraft.getInstance();
        if (open == null || !Objects.equals(client.screen, open.screen)) {
            return;
        }
        ShopDeals.Shop shop = ShopReport.listedShop(deals.deals().shops(), open.shopkeeper);
        if (shop == null) {
            return;
        }
        Coverage coverage = coverage(cache, open.screen);
        if (coverage.offers() == 0) {
            return;
        }
        Component label = Component.literal("Map art (" + coverage.had() + " of " + coverage.offers() + ")");
        Screen screen = open.screen;
        Button button = open.button;
        if (button != null && Screens.getButtons(screen).contains(button)) {
            if (!button.getMessage().getString().equals(label.getString())) {
                button.setMessage(label);
            }
            return;
        }
        int y = Math.min((screen.height + WINDOW_HEIGHT) / 2 + BUTTON_GAP, screen.height - BUTTON_HEIGHT - BUTTON_GAP);
        Position place = shop.place();
        button = Button.builder(label, pressed -> openGallery(client, place))
                .bounds((screen.width - BUTTON_WIDTH) / 2, y, BUTTON_WIDTH, BUTTON_HEIGHT)
                .tooltip(Tooltip.create(Component.literal("The pictures of this shop's map art you passed, to add to"
                        + " the PVC Trades website. The rest show up once you walk past their item frames.")))
                .build();
        open.button = button;
        Screens.getButtons(screen).add(button);
    }

    /** One chat line for the new pictures: after a wait for more, at most every half minute. */
    private void tell(MapArtCache cache, long now) {
        MapArtNotice.Due due = notice.due(now);
        if (due.isEmpty() || !config.mapArtNotice) {
            return;
        }
        String text = MapArtNotice.text(cache, due);
        if (text == null) {
            return;
        }
        Component view = Component.literal("[View]")
                .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.RunCommand("/pvctrades maps"))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Open the map art gallery"))));
        Minecraft.getInstance()
                .gui
                .getChat()
                .addMessage(Component.literal("[PVC Trades] ")
                        .withStyle(ChatFormatting.GREEN)
                        .append(Component.literal(text + " ").withStyle(ChatFormatting.WHITE))
                        .append(view));
    }

    private void fetchIndex(long now) {
        if (fetching || (lastIndexFetch != Long.MIN_VALUE && now - lastIndexFetch < INDEX_REFRESH_MS)) {
            return;
        }
        lastIndexFetch = now;
        fetching = true;
        MapArtIndexFetcher current = fetcher;
        if (current == null || !config.historyUrl.equals(fetcherUrl)) {
            current = new MapArtIndexFetcher(URI.create(config.historyUrl), userAgent);
            fetcher = current;
            fetcherUrl = config.historyUrl;
        }
        CompletableFuture<?> unused = current.fetch()
                .whenCompleteAsync(
                        (fetched, error) -> {
                            fetching = false;
                            if (error != null) {
                                LOG.debug("Map art index not fetched: {}", error.toString());
                            } else if (fetched != null) {
                                fetched.ifPresent(this::accept);
                            }
                        },
                        Minecraft.getInstance());
    }

    /** Uses the website's index (from the Worker, or the game test). */
    void accept(MapArtIndex fetched) {
        index = fetched;
        markedRevision = -1;
    }

    private static Picture.Seen seen(Picture.Kind kind, BlockPos block, String world) {
        return new Picture.Seen(kind, block.getX(), block.getY(), block.getZ(), world);
    }

    /** An item's type as the feed writes it, e.g. {@code RED_BUNDLE}. */
    private static String itemType(ItemStack stack) {
        return ShopReport.itemType(stack.getItemHolder().getRegisteredName());
    }

    /** An item's custom name as plain text, empty for none. */
    private static String name(ItemStack stack) {
        Component custom = stack.getCustomName();
        return custom == null ? "" : custom.getString();
    }
}
