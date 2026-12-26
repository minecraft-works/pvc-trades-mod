package com.minecraftworks.pvctrades.client.mapart;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.level.material.MapColor;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.client.collect.ItemReader;
import com.minecraftworks.pvctrades.client.screen.MapArtScreen;
import com.minecraftworks.pvctrades.client.shops.DealsController;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.collect.CollectableQueue;
import com.minecraftworks.pvctrades.collect.SeenItem;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.ColorBatch;
import com.minecraftworks.pvctrades.mapart.FoundIndicator;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtColors;
import com.minecraftworks.pvctrades.mapart.MapArtFiles;
import com.minecraftworks.pvctrades.mapart.MapArtIndex;
import com.minecraftworks.pvctrades.mapart.MapArtNotice;
import com.minecraftworks.pvctrades.mapart.MapArtWalls;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.mapart.SendProgress;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Collects the map art pictures the server sends (ADR-049 in the web repository): on the trade server it looks at the
 * filled maps around the player ({@link MapArtScanner}), keeps the pictures in a cache per server (opened and saved
 * off the client thread, {@link MapArtFiles}), links them to the listed shops' items, finds the larger pictures
 * ({@link MapArtWalls}), and sends them all to the website by itself ({@link MapArtSync}, paired games only), with
 * now and then one line in the chat. Used on the client thread.
 */
public final class MapArtController {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    private static final int RGB = 0xFFFFFF;
    /** How long leaving the game waits for the cache's files to be written. */
    private static final long FLUSH_SECONDS = 5;

    private final ModConfig config;
    private final SyncController sync;
    private final DealsController deals;
    private final Consumer<String> say;
    private final LongSupplier clock;
    private final Path folder;
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "PVC Trades map art");
        thread.setDaemon(true);
        return thread;
    });
    private final Executor clientThread = task -> Minecraft.getInstance().execute(task);
    private final MapArtNotice notice = new MapArtNotice();
    private final MapArtScanner scanner;
    private final MapArtSync website;

    private @Nullable MapArtCache cache;
    private @Nullable MapArtColors colors;
    private @Nullable MapArtWalls walls;
    /** The server whose cache is open or being opened. */
    private @Nullable String cacheServer;
    /** Counts the caches asked for: one opened after another was asked for is let go. */
    private int opening;

    /** The shop deals snapshot the names were last linked with. */
    private long linkedAt = -1;

    private FoundIndicator found = new FoundIndicator();
    private @Nullable String foundText;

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
        this.clock = clock;
        this.folder = folder;
        this.website = new MapArtSync(config, sync, say, userAgent, clock, clientThread);
        this.scanner =
                new MapArtScanner(config, deals, MapArtController::chat, website::bundlesOffered, (stack, place) -> {
                    SeenItem item = ItemReader.read(stack);
                    if (item != null) {
                        website.itemSeen(item, place);
                    }
                });
    }

    /** Looks at the maps around the player a bit further each tick, while on the trade server. */
    public void tick(Minecraft client) {
        ClientLevel level = client.level;
        LocalPlayer player = client.player;
        if (!sync.isInTradeWorld() || level == null || player == null) {
            return;
        }
        MapArtCache current = cache(client);
        MapArtWalls finder = walls;
        if (current == null || finder == null) {
            // Still being read from its files
            return;
        }
        long now = clock.getAsLong();
        website.tick(now);
        MapArtScanner.Look look = scanner.tick(client, level, player, current, now);
        if (look == null) {
            return;
        }
        List<String> added = look.added();
        Position at = new Position(player.getX(), player.getY(), player.getZ(), PvcTradesClient.world(level));
        List<String> pieces = finder.find(at, look.waiting(), look.framesSeen(), added, now);
        notice.found(added, pieces, now);
        showFound(current, added, pieces, now);
        ShopDeals document = deals.deals();
        if (document.at() != linkedAt) {
            linkedAt = document.at();
            current.linkByName(document.shops(), now);
        } else if (!added.isEmpty()) {
            current.linkByName(document.shops(), added, now);
        }
        website.looked(current, !added.isEmpty() || !pieces.isEmpty(), now);
        tell(current, now);
        current.saveIfDue(now);
    }

    /** The player left the server: the cache is saved and let go. */
    public void left() {
        MapArtCache current = cache;
        if (current != null) {
            current.save();
        }
        cache = null;
        colors = null;
        walls = null;
        cacheServer = null;
        opening++;
        scanner.left();
        website.left();
        notice.clear();
        found = new FoundIndicator();
        foundText = null;
    }

    /** How sending goes now ({@link SendProgress.View#IDLE} when nothing waits): the same object until it changes. */
    public SendProgress.View progress() {
        return website.progress();
    }

    /** The HUD's line on what was just found; the website's pictures and larger pictures aren't new. */
    private void showFound(MapArtCache cache, List<String> added, List<String> keys, long now) {
        MapArtIndex known = website.index();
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
        scanner.tradeWindowOpened(screen, shopkeeper);
    }

    /** The cache of the server the player is on; {@code null} when not on the trade server, or while it opens. */
    public @Nullable MapArtCache cache() {
        Minecraft client = Minecraft.getInstance();
        return sync.isInTradeWorld() && client.level != null ? cache(client) : null;
    }

    /** Whether map art can be sent: on the trade server with a paired game. */
    public boolean canSend() {
        return website.canSend();
    }

    /** Opens the list of the collected pictures. */
    public void openGallery(Minecraft client) {
        MapArtCache current = cache();
        MapArtColors pictures = colors;
        if (current == null || pictures == null) {
            say.accept(
                    cacheServer != null && sync.isInTradeWorld()
                            ? "The map art pictures are still being read; try again in a moment."
                            : "Map art pictures are collected on " + String.join(" or ", config.servers) + ".");
            return;
        }
        client.gui.setScreen(new MapArtScreen(this, current, pictures));
    }

    /** Whether a picture's hash or a piece's key waits to be sent or is being sent. */
    public boolean isQueued(String id) {
        return website.isQueued(id);
    }

    /** Why a picture or piece could not be sent this session, {@code null} when it didn't fail. */
    public @Nullable String failure(String id) {
        return website.failure(id);
    }

    /** Why nothing is sent, {@code null} while it sends (or has nothing to send). */
    public @Nullable String notSending() {
        return website.notSending();
    }

    /** The cache of the server the player is on, opened off this thread the first time: {@code null} until then. */
    private @Nullable MapArtCache cache(Minecraft client) {
        ServerData server = client.getCurrentServer();
        String name = server == null || client.isLocalServer() ? "singleplayer" : server.ip;
        if (!name.equals(cacheServer)) {
            open(name);
        }
        return cache;
    }

    private void open(String server) {
        MapArtCache current = cache;
        if (current != null) {
            current.save();
        }
        cache = null;
        colors = null;
        walls = null;
        cacheServer = server;
        int asked = ++opening;
        scanner.reset();
        MapArtFiles files = new MapArtFiles(folder.resolve(MapArtFiles.folderName(server)), io);
        CompletableFuture<?> _ = files.open()
                .whenCompleteAsync(
                        (opened, error) -> {
                            if (asked != opening) {
                                return;
                            }
                            if (error != null) {
                                LOG.warn("Could not open the map art pictures of {}", server, error);
                                return;
                            }
                            opened(opened, files);
                        },
                        clientThread);
    }

    private void opened(MapArtCache opened, MapArtFiles files) {
        MapArtColors pictures = new MapArtColors(opened::unsaved, files::read, clientThread);
        cache = opened;
        colors = pictures;
        walls = new MapArtWalls(opened, MapArtController::rgb, new ColorBatch(pictures));
        linkedAt = -1;
        website.opened(opened, pictures);
    }

    /** The game's map colour of an index, as RGB. */
    private static int rgb(int index) {
        return index < MapColors.PALETTE_SIZE ? MapColor.getColorFromPackedId(index) & RGB : 0;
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

    /** The server's items seen and waiting to be sent to the website's Collectables page (the game test reads them). */
    public List<CollectableQueue.Entry> collectablesWaiting() {
        return website.collectablesWaiting();
    }

    /** One-line progress of the collectables upload queue, for {@code /pvctrades collectables}. */
    public String collectablesStatus() {
        return website.collectablesStatus(clock.getAsLong());
    }

    /** The website's index, {@code null} before it was fetched. */
    public @Nullable MapArtIndex index() {
        return website.index();
    }

    /** Uses the website's index (from the Worker, or the game test). */
    void accept(MapArtIndex fetched) {
        website.accept(fetched);
    }
}
