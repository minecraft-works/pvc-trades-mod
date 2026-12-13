package com.minecraftworks.pvctrades;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.FoundIndicator;
import com.minecraftworks.pvctrades.mapart.FrameMemory;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtBundleQueue;
import com.minecraftworks.pvctrades.mapart.MapArtBundleReport;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtIndex;
import com.minecraftworks.pvctrades.mapart.MapArtIndexFetcher;
import com.minecraftworks.pvctrades.mapart.MapArtNotice;
import com.minecraftworks.pvctrades.mapart.MapArtSendQueue;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.NamePieces;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.mapart.PieceDetector;
import com.minecraftworks.pvctrades.mapart.PlaceQueue;
import com.minecraftworks.pvctrades.mapart.RequestPacer;
import com.minecraftworks.pvctrades.mapart.SendProgress;
import com.minecraftworks.pvctrades.mapart.TradeWindowMaps;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.sync.SyncApi;

/**
 * Collects the map art pictures the server sends (ADR-049 in the web repository): once a second on the trade
 * server it looks at the filled maps in the inventory, in item frames and in an open trade window, keeps the
 * pictures in a cache per server, links them to the listed shops' items, finds the larger pictures, and sends them
 * all to the website by itself (paired games only), with now and then one line in the chat. A listed shop's trade
 * window that offers map art gets one line in the chat, and its bundles go to the website. Used on the client
 * thread.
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
    /** What to send is looked for at least this often (ticks), for the larger pictures that have stood long enough. */
    private static final int FILL_EVERY_TICKS = 200;

    private static final int CHUNK_SHIFT = 4;
    private static final int RGB = 0xFFFFFF;
    private static final int TOO_MANY = 429;
    /** How long leaving the game waits for the cache's files to be written. */
    private static final long FLUSH_SECONDS = 5;

    /** The trade window open now, and where its shopkeeper stands. */
    private record TradeWindow(MerchantScreen screen, Position shopkeeper) {}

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
    /** Unlocked maps' last hashes, kept only with the checksum of the colours they were worked out from. */
    private final Map<Integer, Checked> unlockedHashes = new HashMap<>();

    private @Nullable MapArtCache cache;
    private @Nullable String cacheServer;
    private @Nullable TradeWindow window;
    /** The trade window whose offers were looked at once: its chat line said, its bundles queued. */
    private @Nullable MerchantScreen looked;

    private final RequestPacer pacer = new RequestPacer();
    private final Executor clientThread = task -> Minecraft.getInstance().execute(task);
    private MapArtBundleQueue bundles = new MapArtBundleQueue(pacer, clientThread);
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
    /** When the index was last read (a 304 too): what was sent before shows by then, unless removed there. */
    private long indexReadAt;

    private @Nullable MapArtIndexFetcher fetcher;
    private @Nullable String fetcherUrl;
    private boolean fetching;
    /** Whether the website's index was asked for once (fetched or not): only then is anything sent. */
    private boolean indexTried;

    private long lastIndexFetch = Long.MIN_VALUE;
    /** The shop deals snapshot the names were last linked with. */
    private long linkedAt = -1;

    private long markedRevision = -1;
    private long filledRevision = -1;
    private int ticks;
    private SendProgress progress = new SendProgress();
    /** What the list's header shows of sending: replaced only when it changes, so its text is made only then. */
    private SendProgress.View view = SendProgress.View.IDLE;

    private FoundIndicator found = new FoundIndicator();
    private @Nullable String foundText;
    private boolean stopTold;
    private boolean unpairedTold;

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
        // Before the pictures: a shop's bundles are one request, which a long queue of pictures would hold back
        bundles.tick(now, bundlesApi());
        MapArtSendQueue sending = queue;
        if (sending != null) {
            MapArtSendQueue.Api api = api();
            sending.tick(now, api);
            followProgress(sending, api == null, now);
        }
        // A trade window is looked at as soon as its offers come, not up to a second later: it may close by then
        if (++ticks % SCAN_TICKS != 0 && !offersCame(client)) {
            return;
        }
        List<PieceDetector.Frame> waiting = new ArrayList<>();
        List<String> added = scan(client, level, player, current, waiting, now);
        List<String> pieces = new ArrayList<>(findWalls(current, PvcTradesClient.world(level), player, waiting, now));
        if (!added.isEmpty()) {
            pieces.addAll(namePieces(current, now));
        }
        notice.found(added, pieces, now);
        showFound(current, added, pieces, now);
        ShopDeals document = deals.deals();
        if (document.at() != linkedAt) {
            linkedAt = document.at();
            current.linkByName(document.shops(), now);
        } else if (!added.isEmpty()) {
            current.linkByName(document.shops(), added, now);
        }
        fetchIndex(now);
        // Only with a fetched index: the empty one before it would show nothing on the website
        MapArtIndex known = index;
        if (known != null && current.revision() != markedRevision) {
            current.markOnSite(known, indexReadAt, now);
            markedRevision = current.revision();
        }
        if (sending != null
                && indexTried
                && canSend()
                && (current.revision() != filledRevision || ticks % FILL_EVERY_TICKS == 0)) {
            sending.fill(now);
            filledRevision = current.revision();
        }
        if (sending != null) {
            tellStopped(sending, !added.isEmpty() || !pieces.isEmpty());
        }
        tell(current, now);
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
        CompletableFuture<?> _ = syncApi()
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
        looked = null;
        queue = null;
        bundles = new MapArtBundleQueue(pacer, clientThread);
        hashes.clear();
        unlockedHashes.clear();
        notice.clear();
        progress = new SendProgress();
        view = SendProgress.View.IDLE;
        found = new FoundIndicator();
        foundText = null;
        stopTold = false;
        unpairedTold = false;
    }

    /** Follows the send queue for the list's header. */
    private void followProgress(MapArtSendQueue sending, boolean paused, long now) {
        int waiting = sending.waiting();
        progress.update(waiting);
        SendProgress.View next = progress.view(waiting, pacer.next(), paused, now);
        if (!next.equals(view)) {
            view = next;
        }
    }

    /** How sending goes now ({@link SendProgress.View#IDLE} when nothing waits): the same object until it changes. */
    public SendProgress.View progress() {
        return view;
    }

    /** The HUD's line on what was just found; the website's pictures and larger pictures aren't new. */
    private void showFound(MapArtCache cache, List<String> added, List<String> keys, long now) {
        MapArtIndex known = index;
        List<String> pictures = known == null
                ? added
                : added.stream().filter(hash -> !known.inGallery(hash)).toList();
        Map<String, Piece.Layout> larger = new LinkedHashMap<>();
        for (String key : keys) {
            Piece piece = cache.piece(key);
            if (piece != null && (known == null || !known.hasPiece(key))) {
                larger.put(key, piece.layout());
            }
        }
        if (found.found(pictures, larger, now)) {
            foundText = found.text(now);
        }
    }

    /** "Map art: +3 found" while something was just found, else {@code null}: the same string until it changes. */
    public @Nullable String foundLine() {
        return found.isShown(clock.getAsLong()) ? foundText : null;
    }

    /** How opaque the found line is now, 0–1: it fades out at its end. */
    public float foundOpacity() {
        return found.opacity(clock.getAsLong());
    }

    /** Says once a session when map art found can't be sent for good: the account may not, or the game isn't paired. */
    private void tellStopped(MapArtSendQueue sending, boolean foundSome) {
        if (!stopTold && sending.isStopped()) {
            stopTold = true;
            say.accept("Map art is no longer sent this session: this account may not add it. It stays saved here.");
        } else if (!unpairedTold && foundSome && config.pairedToken() == null) {
            unpairedTold = true;
            say.accept("Map art is saved here but not sent: pair this game (/pvctrades pair <code>) to add it to"
                    + " PVC Trades.");
        }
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
     * A trade window opened, of the shopkeeper at a place: its offers are looked at as soon as they come, then with the
     * rest. The same window again (rebuilt on a resize) is the same opening.
     */
    public void tradeWindowOpened(MerchantScreen screen, Position shopkeeper) {
        window = new TradeWindow(screen, shopkeeper);
    }

    /** Whether the open trade window's offers came and weren't looked at yet. */
    private boolean offersCame(Minecraft client) {
        TradeWindow open = window;
        return open != null
                && !open.screen().equals(looked)
                && open.screen().equals(client.gui.screen())
                && !open.screen().getMenu().getOffers().isEmpty();
    }

    /** The cache of the server the player is on; {@code null} when not on the trade server. */
    public @Nullable MapArtCache cache() {
        Minecraft client = Minecraft.getInstance();
        return sync.isInTradeWorld() && client.level != null ? cache(client) : null;
    }

    /** Whether map art can be sent: on the trade server with a paired game. */
    public boolean canSend() {
        return sync.isActive() && config.pairedToken() != null;
    }

    /** Opens the list of the collected pictures. */
    public void openGallery(Minecraft client) {
        MapArtCache current = cache();
        if (current == null) {
            say.accept("Map art pictures are collected on " + String.join(" or ", config.servers) + ".");
            return;
        }
        client.gui.setScreen(new MapArtScreen(this, current));
    }

    /** Whether a picture's hash or a piece's key waits to be sent or is being sent. */
    public boolean isQueued(String id) {
        MapArtSendQueue current = queue;
        return current != null && current.isQueued(id);
    }

    /** Why a picture or piece could not be sent this session, {@code null} when it didn't fail. */
    public @Nullable String failure(String id) {
        MapArtSendQueue current = queue;
        return current == null ? null : current.failure(id);
    }

    /** Why nothing is sent, {@code null} while it sends (or has nothing to send). */
    public @Nullable String notSending() {
        MapArtSendQueue current = queue;
        if (current != null && current.isStopped()) {
            return "This account may not add map art.";
        }
        return canSend() ? null : "Pair this game (/pvctrades pair) to send them to the website.";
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

    /** {@code POST /map-art/bundles} with this game's token; {@code null} while it can't send. */
    private @Nullable Function<JsonObject, CompletableFuture<Boolean>> bundlesApi() {
        String token = config.pairedToken();
        if (token == null || !sync.isActive()) {
            return null;
        }
        return body -> syncApi().reportMapArtBundles(token, body);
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

    private MapArtCache cache(Minecraft client) {
        ServerData server = client.getCurrentServer();
        String name = server == null || client.isLocalServer() ? "singleplayer" : server.ip;
        MapArtCache current = cache;
        if (current == null || !name.equals(cacheServer)) {
            if (current != null) {
                current.save();
            }
            hashes.clear();
            unlockedHashes.clear();
            current = new MapArtCache(folder.resolve(MapArtCache.folderName(name)), io);
            cache = current;
            cacheServer = name;
            markedRevision = -1;
            filledRevision = -1;
            linkedAt = -1;
            wallsRevision = -1;
            piecesChecked = false;
            queue = new MapArtSendQueue(current, pacer, Minecraft.getInstance(), outcome -> progress.answered());
        }
        return current;
    }

    /**
     * The filled maps the client can see: the inventory, item frames (glow and invisible ones too: all are
     * {@link ItemFrame}s among the level's entities), item displays (maps shown large by a server), the open trade
     * window's offers.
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
            if (entity instanceof Display.ItemDisplay display) {
                // A place to visit like a frame, but scaled and turned at will: one picture each, never part of a
                // wall (its maps' names may still make a larger picture)
                see(
                        level,
                        cache,
                        display.getItemStack(),
                        seen(Picture.Kind.FRAME, display.blockPosition(), world),
                        false,
                        now,
                        added);
            } else if (entity instanceof ItemFrame frame) {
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
                    // Empty, another item, or a map not collected (unlocked and unnamed)
                    cache.forgetFrame(world, block.getX(), block.getY(), block.getZ(), facing, now);
                }
            }
        }
        forgetGoneFrames(level, player, cache, world, framesSeen, now);
        TradeWindow open = window;
        if (open != null && Objects.equals(client.gui.screen(), open.screen())) {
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

    /**
     * Collects and links the maps a trade window offers, as themselves or in bundles (their pictures are known by map
     * id when the server sent them elsewhere, e.g. on the shop's wall). The first look once its offers came says in
     * the chat what map art a listed shop offers and queues its bundles for the website.
     */
    private void scanOffers(
            ClientLevel level, MapArtCache cache, TradeWindow open, Picture.Seen seen, long now, List<String> added) {
        List<TradeWindowMaps.Offer> offers = new ArrayList<>();
        List<ItemStack> maps = new ArrayList<>();
        MerchantOffers all = open.screen().getMenu().getOffers();
        for (MerchantOffer offer : all) {
            ItemStack result = offer.getResult();
            boolean map = result.is(Items.FILLED_MAP);
            List<ItemStack> held = map ? List.of(result) : bundled(result);
            if (held.isEmpty()) {
                continue;
            }
            List<@Nullable Integer> ids = new ArrayList<>();
            for (ItemStack stack : held) {
                MapId id = stack.get(DataComponents.MAP_ID);
                ids.add(id == null ? null : id.id());
            }
            offers.add(new TradeWindowMaps.Offer(map ? Link.FILLED_MAP : itemType(result), name(result), ids));
            maps.addAll(held);
        }
        TradeWindowMaps art = TradeWindowMaps.of(offers);
        List<ShopDeals.Shop> shops = deals.deals().shops();
        art.links(shops, open.shopkeeper()).forEach((id, link) -> cache.offer(id, link, now));
        for (ItemStack map : maps) {
            see(level, cache, map, seen, true, now, added);
        }
        if (all.isEmpty() || open.screen().equals(looked)) {
            return;
        }
        looked = open.screen();
        ShopDeals.Shop shop = ShopReport.listedShop(shops, open.shopkeeper());
        if (shop == null || art.isEmpty()) {
            return;
        }
        String line = art.notice(id -> cache.byMapId(id) != null);
        if (line != null && config.mapArtNotice) {
            chat(Component.literal(line).withStyle(ChatFormatting.WHITE));
        }
        bundles.offered(MapArtBundleReport.of(shop.place(), art.bundles()), now);
    }

    /**
     * Keeps a filled map's picture: a locked one, any a trade window offers, and a named unlocked one that hangs
     * ({@link MapArtCache#collects}); its hash, {@code null} for none. An unlocked map is hashed again whenever its
     * colours change, and its new picture takes the old one's place.
     */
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
        String name = name(stack);
        boolean hung = seen.kind() == Picture.Kind.FRAME;
        if (id == null || data == null || !MapArtCache.collects(data.locked, offered, hung, name)) {
            return null;
        }
        byte[] colors = data.colors;
        String hash = data.locked ? lockedHash(id.id(), colors) : unlockedHash(id.id(), colors);
        if (hash == null) {
            return null;
        }
        MapArtCache.Sighting sighting = new MapArtCache.Sighting(hash, id.id(), name, seen);
        boolean art = !data.locked && !offered;
        if (art ? cache.seeUnlocked(sighting, colors, now) : cache.see(sighting, colors, now)) {
            added.add(hash);
        }
        return hash;
    }

    /** A locked map's hash, worked out once a session: a locked map never changes. */
    private @Nullable String lockedHash(int id, byte[] colors) {
        String hash = hashes.get(id);
        if (hash == null && MapColors.isPicture(colors)) {
            hash = MapColors.hash(colors);
            hashes.put(id, hash);
        }
        return hash;
    }

    /** An unlocked map's hash, worked out again whenever its colours change (a cheap checksum tells). */
    private @Nullable String unlockedHash(int id, byte[] colors) {
        int checksum = Arrays.hashCode(colors);
        Checked known = unlockedHashes.get(id);
        if (known != null && known.checksum() == checksum) {
            return known.hash();
        }
        String hash = MapColors.isPicture(colors) ? MapColors.hash(colors) : null;
        unlockedHashes.put(id, new Checked(checksum, hash));
        return hash;
    }

    /** An unlocked map's colours' checksum and their hash ({@code null}: no picture). */
    private record Checked(int checksum, @Nullable String hash) {}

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

    /** The chat's one line about map art found, now and then (when the setting allows). */
    private void tell(MapArtCache cache, long now) {
        String text = notice.due(cache, now);
        if (text == null || !config.mapArtNotice) {
            return;
        }
        Component view = Component.literal("[View]")
                .withStyle(style -> style.withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.RunCommand("/pvctrades maps"))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("List the map art collected"))));
        chat(Component.literal(text + " ").withStyle(ChatFormatting.WHITE).append(view));
    }

    /** A line in the chat after "[PVC Trades]". */
    private static void chat(Component line) {
        Minecraft.getInstance()
                .gui
                .hud
                .getChat()
                .addClientSystemMessage(Component.literal("[PVC Trades] ")
                        .withStyle(ChatFormatting.GREEN)
                        .append(line));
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
        CompletableFuture<?> _ = current.fetch()
                .whenCompleteAsync(
                        (fetched, error) -> {
                            fetching = false;
                            indexTried = true;
                            if (error != null) {
                                LOG.debug("Map art index not fetched: {}", error.toString());
                            } else if (fetched != null) {
                                indexReadAt = clock.getAsLong();
                                // Unchanged (304) or not, it is newer: the pieces sent are looked at again
                                markedRevision = -1;
                                fetched.ifPresent(this::accept);
                            }
                        },
                        Minecraft.getInstance());
    }

    /** The website's index, {@code null} before it was fetched. */
    public @Nullable MapArtIndex index() {
        return index;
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
        return ShopReport.itemType(stack.typeHolder().getRegisteredName());
    }

    /** An item's custom name as plain text, empty for none. */
    private static String name(ItemStack stack) {
        Component custom = stack.getCustomName();
        return custom == null ? "" : custom.getString();
    }
}
