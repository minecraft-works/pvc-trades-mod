package com.minecraftworks.pvctrades;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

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
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtIndex;
import com.minecraftworks.pvctrades.mapart.MapArtIndexFetcher;
import com.minecraftworks.pvctrades.mapart.MapArtLinker;
import com.minecraftworks.pvctrades.mapart.MapArtNotice;
import com.minecraftworks.pvctrades.mapart.MapArtReport;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.mapart.PieceDetector;
import com.minecraftworks.pvctrades.mapart.PlaceQueue;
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
    /** How long leaving the game waits for the cache's files to be written. */
    private static final long FLUSH_SECONDS = 5;

    private static final int WINDOW_HEIGHT = 166;
    private static final int BUTTON_WIDTH = 150;
    private static final int BUTTON_HEIGHT = 20;
    private static final int BUTTON_GAP = 4;

    /** The outcome of sending a picture. */
    public enum Sent {
        PUBLISHED,
        PENDING,
        FAILED
    }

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
    private @Nullable PieceUpload upload;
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
        if (++ticks % SCAN_TICKS != 0) {
            return;
        }
        MapArtCache current = cache(client);
        long now = clock.getAsLong();
        List<PieceDetector.Frame> frames = new ArrayList<>();
        List<String> added = scan(client, level, player, current, frames, now);
        notice.arrived(added, now);
        String world = PvcTradesClient.world(level);
        List<String> walls = new ArrayList<>();
        for (PieceDetector.Found found : PieceDetector.find(frames)) {
            if (current.seePiece(found, world, now)) {
                walls.add(found.layout().key());
            }
        }
        notice.arrivedPieces(walls, now);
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
                || (lastPlacesSent != Long.MIN_VALUE && now - lastPlacesSent < PLACES_EVERY_MS)) {
            return;
        }
        List<PlaceQueue.Entry> batch = current.placesDue();
        if (batch.isEmpty()) {
            return;
        }
        lastPlacesSent = now;
        sendingPlaces = true;
        CompletableFuture<?> unused = new SyncApi(URI.create(config.syncUrl), userAgent)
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
        PieceUpload running = upload;
        if (running != null) {
            running.cancel();
        }
        upload = null;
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
     * Sends a picture to the website ({@code POST /map-art}), with its link when it has one: on its own it goes to
     * the website's gallery; a picture sent before goes again only to add its link.
     *
     * @param done told on the client thread how it went, with a line for the player
     */
    public void send(Picture picture, BiConsumer<Sent, String> done) {
        MapArtCache current = cache;
        String token = config.pairedToken();
        Link link = picture.link();
        byte[] colors = current == null ? null : current.colors(picture.hash());
        if (current == null || token == null || colors == null || !picture.canAdd()) {
            done.accept(Sent.FAILED, "This picture can't be sent now.");
            return;
        }
        boolean linkOnly = picture.needsLink();
        String what = link == null
                ? picture.name().isEmpty() ? "the picture" : "“" + picture.name() + "”"
                : (linkOnly ? "the link to " : "the picture of ") + link.describeItem();
        MapArtReport report = MapArtReport.of(picture, link, colors);
        CompletableFuture<?> unused = new SyncApi(URI.create(config.syncUrl), userAgent)
                .reportMapArt(token, report.toJson())
                .whenCompleteAsync(
                        (published, error) -> {
                            if (error != null) {
                                LOG.warn("Could not send the map art picture", error);
                                String line = "Could not add the picture: " + reason(SyncApi.cause(error));
                                say.accept(line);
                                done.accept(Sent.FAILED, line);
                                return;
                            }
                            boolean live = Boolean.TRUE.equals(published);
                            current.sent(picture.hash(), link, report.seen(), live, clock.getAsLong());
                            String line = live
                                    ? "Added " + what + " to PVC Trades. The website shows it within a few minutes."
                                    : "Sent " + what + " for review: the website shows it"
                                            + " once the site owner trusts your account.";
                            say.accept(line);
                            done.accept(live ? Sent.PUBLISHED : Sent.PENDING, line);
                        },
                        Minecraft.getInstance());
    }

    /**
     * Adds a larger picture: its maps the website lacks, then the piece. One at a time.
     *
     * @param done told on the client thread how it went, with a line for the player
     */
    public void sendPiece(Piece piece, BiConsumer<Sent, String> done) {
        MapArtCache current = cache;
        String token = config.pairedToken();
        PieceUpload running = upload;
        if (current == null || token == null || !piece.canAdd()) {
            done.accept(Sent.FAILED, "This larger picture can't be sent now.");
            return;
        }
        if (running != null && !running.isFinished()) {
            done.accept(Sent.FAILED, "Wait until the larger picture being added is in.");
            return;
        }
        PieceUpload next = new PieceUpload(
                new SyncApi(URI.create(config.syncUrl), userAgent),
                token,
                current,
                piece,
                clock,
                Minecraft.getInstance(),
                (sent, line) -> {
                    say.accept(line);
                    done.accept(sent, line);
                });
        upload = next;
        next.start();
    }

    /** How adding a larger picture goes, e.g. "Adding 3 of 7…"; {@code null} when it isn't being added. */
    public @Nullable String pieceProgress(String key) {
        PieceUpload running = upload;
        return running != null && !running.isFinished() && running.key().equals(key) ? running.progress() : null;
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
        }
        return current;
    }

    /**
     * The filled maps the client can see: the inventory, item frames, the open trade window's offers.
     *
     * @param frames gets every item frame, for the larger pictures
     */
    private List<String> scan(
            Minecraft client,
            ClientLevel level,
            LocalPlayer player,
            MapArtCache cache,
            List<PieceDetector.Frame> frames,
            long now) {
        List<String> added = new ArrayList<>();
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
                boolean waiting = hash == null && id != null && level.getMapData(id) == null;
                frames.add(new PieceDetector.Frame(
                        block.getX(),
                        block.getY(),
                        block.getZ(),
                        frame.getDirection().getSerializedName(),
                        hash == null || cache.isForgotten(hash) ? null : hash,
                        waiting,
                        frame.getRotation(),
                        name(item)));
            }
        }
        TradeWindow open = window;
        if (open != null && Objects.equals(client.screen, open.screen)) {
            scanOffers(level, cache, open, seen(Picture.Kind.TRADE, at, world), now, added);
        }
        return added;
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

    /** Why a request failed, for the chat. */
    static String reason(Throwable cause) {
        if (cause instanceof SyncApi.SyncApiException refused) {
            return switch (refused.status()) {
                case 401 -> "this game's pairing is no longer valid.";
                case 429 -> "too many pictures added. Wait a minute and try again.";
                default -> "the server refused it (" + refused.getMessage() + ").";
            };
        }
        return "could not reach the sync server.";
    }
}
