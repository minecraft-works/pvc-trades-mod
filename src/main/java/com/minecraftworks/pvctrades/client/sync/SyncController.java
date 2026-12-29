package com.minecraftworks.pvctrades.client.sync;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.bookmark.Bookmark;
import com.minecraftworks.pvctrades.bookmark.BookmarkColors;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RoutePlan;
import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;
import com.minecraftworks.pvctrades.sync.Entry;
import com.minecraftworks.pvctrades.sync.PresenceThrottle;
import com.minecraftworks.pvctrades.sync.SpeedMeter;
import com.minecraftworks.pvctrades.sync.SyncApi;
import com.minecraftworks.pvctrades.sync.SyncConnection;
import com.minecraftworks.pvctrades.sync.SyncSession;
import com.minecraftworks.pvctrades.sync.Travel;

/**
 * Keeps the sync connection while the player is on the trade server, paired, and hands the session to the route
 * ({@link RouteController}): the connection's lifecycle, pairing, and the messages to and from the account. Used on the
 * client thread.
 */
public final class SyncController implements SyncConnection.Events {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");
    private static final long MAX_MESSAGE_ID = 1L << 53;
    private static final String NO_PLAYER = "no player: loading or changing world";

    private final ModConfig config;
    private final Executor clientThread;
    private final Consumer<String> say;
    private final String userAgent;
    private final SyncSession session =
            new SyncSession(() -> ThreadLocalRandom.current().nextLong(1, MAX_MESSAGE_ID));
    private final SyncConnection connection;
    private final PresenceThrottle presence = new PresenceThrottle();
    private final SpeedMeter speed = new SpeedMeter();
    private final RouteController routes;

    private boolean onTradeServer;
    private boolean inSingleplayer;
    private boolean playerNameChecked;
    /** The name the last tick in the trade world gave, for the {@code gone} presence. */
    private @Nullable String lastPlayerName;

    private @Nullable String lastPresence;
    /** Cached parsed bookmarks for the current sync collection map (avoids per-frame parsing). */
    private @Nullable Map<String, JsonElement> lastBookmarkMap;

    private List<Bookmark> cachedBookmarks = List.of();
    /** Bookmarks added before pairing, flushed into the sync session as soon as pairing succeeds. */
    private final List<Bookmark> unpairedBookmarks = new ArrayList<>();

    /**
     * @param clientThread runs tasks on the client thread
     * @param say          shows a line in the chat
     */
    public SyncController(ModConfig config, Executor clientThread, Consumer<String> say, String userAgent) {
        this.config = config;
        this.clientThread = clientThread;
        this.say = say;
        this.userAgent = userAgent;
        this.connection = new SyncConnection(clientThread, this);
        this.routes = new RouteController(session, say, this::change);
    }

    /**
     * The player joined a server or opened a single-player world.
     *
     * @param serverAddress the server's address, {@code null} in a single-player world
     * @param singleplayer  whether it is a single-player world (also when opened to LAN)
     */
    public void joined(@Nullable String serverAddress, boolean singleplayer) {
        inSingleplayer = singleplayer;
        onTradeServer = singleplayer ? config.singleplayer : config.isTradeServer(serverAddress);
        routes.log("joined " + (singleplayer ? "a single-player world" : serverAddress) + ", trade server: "
                + onTradeServer + ", paired: " + config.isPaired() + ", route "
                + routes.route().size() + " stops");
        if (onTradeServer && config.isPaired()) {
            connect();
        }
    }

    /**
     * Turns the single-player test mode on or off (saved), and applies it at once when
     * in a single-player world: the route shows there and reaching a stop ticks it off
     * in the account, as on the trade server.
     */
    public void setSingleplayer(boolean enabled) {
        config.singleplayer = enabled;
        config.save();
        if (!inSingleplayer) {
            return;
        }
        if (enabled && !onTradeServer) {
            onTradeServer = true;
            if (config.isPaired()) {
                connect();
            }
        } else if (!enabled && onTradeServer) {
            sayGone();
            connection.stop();
            session.disconnected();
            onTradeServer = false;
            routes.leave("test mode off");
        }
    }

    /** The player left the server. */
    public void left() {
        sayGone();
        onTradeServer = false;
        inSingleplayer = false;
        connection.stop();
        session.disconnected();
        routes.leave("left the server");
    }

    /** Joins the sync account of a pairing code made in the web app. */
    public void pair(String code, String deviceName) {
        say.accept("Pairing…");
        CompletableFuture<?> _ = api().claim(code.trim(), deviceName)
                .whenCompleteAsync(
                        (credentials, error) -> {
                            if (error != null || credentials == null) {
                                say.accept(pairingError(
                                        error == null
                                                ? new IllegalStateException("no credentials")
                                                : SyncApi.cause(error)));
                                return;
                            }
                            connection.stop();
                            session.reset();
                            config.token = credentials.token();
                            config.deviceId = credentials.deviceId();
                            config.save();
                            if (!unpairedBookmarks.isEmpty()) {
                                List<Entry> ops = unpairedBookmarks.stream()
                                        .map(bm -> new Entry(Bookmark.COLLECTION, bm.id(), bm.toJson()))
                                        .toList();
                                unpairedBookmarks.clear();
                                change(ops);
                            }
                            say.accept(
                                    "Paired. Your cart's route shows on the screen while you play on the trade server.");
                            if (onTradeServer) {
                                connect();
                            }
                        },
                        clientThread);
    }

    /** Removes this device from the account and forgets its token. */
    public void unpair() {
        String token = config.pairedToken();
        if (token == null) {
            say.accept("This game is not paired.");
            return;
        }
        String deviceId = config.deviceId;
        if (deviceId != null) {
            CompletableFuture<?> _ = api().removeDevice(token, deviceId).whenComplete((ignored, error) -> {
                if (error != null) {
                    LOG.warn("Could not remove the device from the sync account", error);
                }
            });
        }
        forget("Unpaired: this game no longer syncs.");
    }

    /**
     * Updates the route and ticks off the stops the player reached ({@link RouteController}), and sends where the
     * player is to the web pages that watch.
     *
     * @param player     where the player is, or {@code null} when not in a world
     * @param playerName the player's name
     * @param yaw        where the player looks (Minecraft's yaw, degrees)
     * @param travel     how the player moves ({@link PlayerTravel}), {@code null} when not in a world
     * @param look       the place of the shop the player looks at, as the shop deals give it; {@code null} for none
     */
    public void tick(
            @Nullable Position player,
            String playerName,
            double yaw,
            @Nullable Travel travel,
            @Nullable Position look) {
        if (!onTradeServer || player == null || !config.isPaired()) {
            routes.clear(!onTradeServer ? "not on the trade server" : player == null ? NO_PLAYER : "not paired");
            return;
        }
        long now = System.currentTimeMillis();
        speed.add(player, now);
        lastPlayerName = playerName;
        if (session.isReady()) {
            PresenceThrottle.Presence here =
                    new PresenceThrottle.Presence(playerName, player, yaw, travel, speed.speed(), look);
            presence.next(here, session.watchers(), now).ifPresent(this::sendPresence);
        }
        routes.tick(player);
        if (!session.isReady()) {
            return;
        }
        if (!playerNameChecked) {
            playerNameChecked = true;
            JsonElement known = session.collection("prefs").get("player");
            if (known == null || !playerName.equals(known.getAsString())) {
                change(List.of(new Entry("prefs", "player", new JsonPrimitive(playerName))));
            }
        }
    }

    /** The open stops in visiting order. */
    public List<Stop> route() {
        return routes.route();
    }

    /** Personal bookmarks from the synced account (and any queued while unpaired), cached until the collection changes. */
    @SuppressWarnings("ReferenceEquality") // SyncStore.view returns the same Map instance until the collection changes
    public List<Bookmark> bookmarks() {
        Map<String, JsonElement> current = session.collection(Bookmark.COLLECTION);
        if (current != lastBookmarkMap) {
            lastBookmarkMap = current;
            List<Bookmark> parsed = new ArrayList<>(current.size());
            for (Map.Entry<String, JsonElement> entry : current.entrySet()) {
                Bookmark bm = Bookmark.read(entry.getKey(), entry.getValue());
                if (bm != null) {
                    parsed.add(bm);
                }
            }
            cachedBookmarks = List.copyOf(parsed);
        }
        return cachedBookmarks;
    }

    /** Adds a personal bookmark at the player's current block position with a geometric emissive colour. */
    public Bookmark addBookmark(Position player) {
        String id = BookmarkColors.createId(() -> ThreadLocalRandom.current().nextDouble());
        int x = (int) Math.floor(player.x());
        int y = Math.clamp((int) Math.floor(player.y()), -64, 320);
        int z = (int) Math.floor(player.z());
        String color = BookmarkColors.forCoords(x, z, player.world());
        Bookmark created = new Bookmark(id, x, y, z, player.world(), "", color, System.currentTimeMillis(), false);
        if (!config.isPaired()) {
            unpairedBookmarks.add(created);
        }
        change(List.of(new Entry(Bookmark.COLLECTION, id, created.toJson())));
        return created;
    }

    /**
     * Attaches the player's current position in the opposite dimension (Overworld ↔ Nether) to an existing bookmark
     * matched by label (case-insensitive). Returns an error message on mismatch, or {@code null} on success.
     */
    public @Nullable String linkBookmark(String label, Position player) {
        String query = label.trim();
        if (query.isEmpty()) {
            return "Specify a bookmark label to link.";
        }
        Bookmark match = null;
        for (Bookmark bm : bookmarks()) {
            if (bm.label().equalsIgnoreCase(query)) {
                match = bm;
                break;
            }
        }
        if (match == null) {
            return "No bookmark labelled \"" + query + "\" found.";
        }
        String expected = Bookmark.linkedWorldFor(match.world());
        if (expected == null || !expected.equals(player.world())) {
            return "Stand in the "
                    + (expected == null ? "Overworld or Nether" : expected.replace("the_", ""))
                    + " to link \""
                    + match.displayLabel()
                    + "\".";
        }
        int x = (int) Math.floor(player.x());
        int y = Math.clamp((int) Math.floor(player.y()), -64, 320);
        int z = (int) Math.floor(player.z());
        Bookmark updated = match.withLinked(new Bookmark.Linked(x, y, z, player.world()));
        if (!config.isPaired()) {
            unpairedBookmarks.removeIf(item -> item.id().equals(updated.id()));
            unpairedBookmarks.add(updated);
        }
        change(List.of(new Entry(Bookmark.COLLECTION, updated.id(), updated.toJson())));
        return null;
    }

    /** How the route is ordered: the {@code route.plan} value's mode. */
    public RoutePlan.Mode routeMode() {
        return routes.mode();
    }

    /**
     * Says how the route is ordered ({@code /pvctrades route}), or switches it and tells every device
     * ({@code /pvctrades route dynamic|static}). Switching to static keeps the route shown now: the collected stops
     * first, then the open ones in the order shown.
     *
     * @param mode the mode to switch to, {@code null} to only say it
     */
    public void routeMode(RoutePlan.@Nullable Mode mode) {
        if (!config.isPaired()) {
            say.accept("Not paired: in the web app, Sync → Add a device, then /pvctrades pair <code>.");
            return;
        }
        if (mode == null) {
            say.accept(RouteText.mode(routes.plan().mode()) + ". Switch with /pvctrades route dynamic or static.");
            return;
        }
        if (!onTradeServer) {
            say.accept("The route can be switched on " + String.join(" or ", config.servers) + ".");
            return;
        }
        routes.switchMode(mode);
        say.accept(RouteText.mode(mode));
    }

    public boolean isActive() {
        return onTradeServer && config.isPaired();
    }

    /** Whether the player is on the trade server, or in a single-player world in the test mode (paired or not). */
    public boolean isInTradeWorld() {
        return onTradeServer;
    }

    public boolean isConnected() {
        return session.isReady();
    }

    /** The last {@code presence} message sent to the web pages, {@code null} before any (the game test reads it). */
    public @Nullable String lastPresence() {
        return lastPresence;
    }

    /** A line about the sync state, for {@code /pvctrades status}. */
    public String status() {
        if (!config.isPaired()) {
            return "Not paired. In the web app: Sync → Add a device, then /pvctrades pair <code>.";
        }
        if (!onTradeServer) {
            return inSingleplayer
                    ? "Paired. Not active in single-player worlds: /pvctrades singleplayer turns it on for testing."
                    : "Paired. Sync starts when you join " + String.join(" or ", config.servers) + ".";
        }
        if (!session.isReady()) {
            return "Paired, connecting…";
        }
        return "Synced: " + routes.route().size() + " open stops, " + session.watchers() + " other devices online.";
    }

    @Override
    public void opened() {
        String token = config.pairedToken();
        if (token != null) {
            connection.send(session.hello(token));
        }
    }

    @Override
    public void message(String text) {
        SyncSession.Reaction reaction = session.receive(text);
        reaction.replies().forEach(connection::send);
        if (reaction.welcomed()) {
            connection.resetBackoff();
            playerNameChecked = false;
            presence.reset();
        }
        String error = reaction.error();
        if (error != null) {
            LOG.warn("Sync refused a message: {}", error);
        }
        if (reaction.revoked()) {
            forget("This game was removed from your PVC Trades sync.");
        }
    }

    @Override
    public void closed(int code) {
        session.disconnected();
        boolean invalid = code == SyncConnection.CLOSE_UNAUTHORIZED || code == SyncConnection.CLOSE_REVOKED;
        // After a "revoked" message the token is already forgotten
        if (invalid && config.isPaired()) {
            forget("Sync stopped: this game's pairing is no longer valid.");
        }
    }

    /** How long the player still has to stay at a stop to reach it, in milliseconds; {@code -1} when not there. */
    public long arrivalLeft(Stop stop) {
        return routes.arrivalLeft(stop);
    }

    private void change(List<Entry> ops) {
        session.change(ops).ifPresent(connection::send);
    }

    private void sendPresence(String message) {
        lastPresence = message;
        connection.send(message);
    }

    /** Tells the web pages that watch that the player left the trade world, before the connection closes. */
    private void sayGone() {
        String player = lastPlayerName;
        if (onTradeServer && session.isReady() && player != null) {
            presence.gone(player, session.watchers()).ifPresent(this::sendPresence);
        }
        lastPlayerName = null;
        speed.clear();
    }

    private void connect() {
        String token = config.pairedToken();
        if (token != null) {
            connection.start(SyncConnection.socketUri(URI.create(config.syncUrl), token));
        }
    }

    private void forget(String message) {
        connection.stop();
        session.reset();
        lastPresence = null;
        config.unpair();
        config.save();
        routes.clear("unpaired");
        say.accept(message + " To pair again: /pvctrades pair <code>");
    }

    private SyncApi api() {
        return new SyncApi(URI.create(config.syncUrl), userAgent);
    }

    private static String pairingError(Throwable error) {
        if (error instanceof SyncApi.SyncApiException refused) {
            return switch (refused.status()) {
                case 404 -> "That code is wrong, used or expired. Make a new one in the web app: Sync → Add a device.";
                case 409 -> "Your account already has 10 devices. Remove one in the web app first.";
                case 429 -> "Too many tries. Wait a minute and try again.";
                default -> "Pairing failed (" + refused.getMessage() + ").";
            };
        }
        LOG.warn("Pairing failed", error);
        return "Pairing failed: could not reach the sync server.";
    }
}
