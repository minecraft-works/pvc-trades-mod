package com.minecraftworks.pvctrades;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.route.ArrivalTimer;
import com.minecraftworks.pvctrades.route.LiveRoute;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RouteLog;
import com.minecraftworks.pvctrades.route.RoutePlan;
import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;
import com.minecraftworks.pvctrades.sync.Entry;
import com.minecraftworks.pvctrades.sync.PresenceThrottle;
import com.minecraftworks.pvctrades.sync.SyncApi;
import com.minecraftworks.pvctrades.sync.SyncConnection;
import com.minecraftworks.pvctrades.sync.SyncSession;

/**
 * Keeps the route in step with the sync account while the player is on the
 * trade server, and ticks off the stops the player reaches. Used on the client thread.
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

    private boolean onTradeServer;
    private boolean inSingleplayer;
    private final LiveRoute live = new LiveRoute();
    private List<Stop> route = List.of();
    private RoutePlan.Mode mode = RoutePlan.Mode.DYNAMIC;
    private final ArrivalTimer arrivals = new ArrivalTimer();
    private final RouteLog routeLog = new RouteLog();
    /** The next stop last written to the game log, {@code null} while the route is empty. */
    private @Nullable Stop loggedFirst;

    private int loggedOpen;
    private boolean playerNameChecked;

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
        log("joined " + (singleplayer ? "a single-player world" : serverAddress) + ", trade server: " + onTradeServer
                + ", paired: " + config.isPaired() + ", route " + route.size() + " stops");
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
            connection.stop();
            session.disconnected();
            onTradeServer = false;
            clearRoute("test mode off");
            arrivals.clear();
        }
    }

    /** The player left the server. */
    public void left() {
        onTradeServer = false;
        inSingleplayer = false;
        connection.stop();
        session.disconnected();
        clearRoute("left the server");
        arrivals.clear();
    }

    /** Joins the sync account of a pairing code made in the web app. */
    public void pair(String code, String deviceName) {
        say.accept("Pairing…");
        CompletableFuture<?> unused = api().claim(code.trim(), deviceName)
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
            CompletableFuture<?> unused = api().removeDevice(token, deviceId).whenComplete((ignored, error) -> {
                if (error != null) {
                    LOG.warn("Could not remove the device from the sync account", error);
                }
            });
        }
        forget("Unpaired: this game no longer syncs.");
    }

    /**
     * Updates the route, ticks off the stops the player reached, and sends where the player is to the web pages
     * that watch.
     *
     * @param player     where the player is, or {@code null} when not in a world
     * @param playerName the player's name
     * @param yaw        where the player looks (Minecraft's yaw, degrees)
     */
    public void tick(@Nullable Position player, String playerName, double yaw) {
        if (!onTradeServer || player == null || !config.isPaired()) {
            clearRoute(!onTradeServer ? "not on the trade server" : player == null ? NO_PLAYER : "not paired");
            return;
        }
        Map<String, JsonElement> cart = session.collection("cart");
        Set<String> collected = session.collection("progress").keySet();
        List<Stop> previous = route;
        // Planned again at once when the cart, progress or plan changed, here or on another device
        RoutePlan plan = plan();
        mode = plan.mode();
        route = live.update(cart, plan, collected, player);
        followFirst(player, plan, cart.size(), collected.size());
        if (!session.isReady()) {
            return;
        }
        presence.next(playerName, player, yaw, session.watchers(), System.currentTimeMillis())
                .ifPresent(connection::send);
        if (previous.isEmpty() && !route.isEmpty()) {
            say.accept("Route: " + route.size() + (route.size() == 1 ? " stop" : " stops") + ". First: "
                    + RouteText.firstStop(route.getFirst()));
        }
        tickOff(cart, collected, player);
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
        return route;
    }

    /** How the route is ordered: the {@code route.plan} value's mode. */
    public RoutePlan.Mode routeMode() {
        return mode;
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
        RoutePlan plan = plan();
        if (mode == null) {
            say.accept(describe(plan.mode()) + ". Switch with /pvctrades route dynamic or static.");
            return;
        }
        if (!onTradeServer) {
            say.accept("The route can be switched on " + String.join(" or ", config.servers) + ".");
            return;
        }
        long now = System.currentTimeMillis();
        RoutePlan next;
        if (mode == RoutePlan.Mode.STATIC) {
            Map<String, JsonElement> cart = session.collection("cart");
            Set<String> collected = session.collection("progress").keySet();
            List<String> shown = route.stream().map(Stop::key).toList();
            next = plan.frozen(cart.keySet(), collected, shown, now);
        } else {
            next = plan.withMode(mode, now);
        }
        change(List.of(new Entry(
                "route", "plan", next.toJson(session.collection("route").get("plan")))));
        say.accept(describe(mode));
    }

    private RoutePlan plan() {
        return RoutePlan.parse(session.collection("route").get("plan"));
    }

    private static String describe(RoutePlan.Mode mode) {
        return mode == RoutePlan.Mode.STATIC
                ? "Route: static (keeps its order)"
                : "Route: dynamic (shortest from where you are)";
    }

    private void clearRoute(String why) {
        if (loggedFirst != null) {
            log(RouteLog.emptied(why, loggedOpen));
            loggedFirst = null;
        }
        live.clear();
        route = List.of();
        mode = RoutePlan.Mode.DYNAMIC;
    }

    /** Writes to the game log when the route's next stop changes, and when the route goes empty or comes back. */
    private void followFirst(Position player, RoutePlan plan, int cartEntries, int collected) {
        Stop before = loggedFirst;
        String sync = session.isReady() ? "" : ", sync not connected yet";
        if (route.isEmpty()) {
            if (before != null) {
                log(RouteLog.emptied(
                        "no open stops: " + cartEntries + " cart entries, " + collected + " collected" + sync,
                        loggedOpen));
                loggedFirst = null;
            }
            return;
        }
        Stop first = route.getFirst();
        loggedOpen = route.size();
        if (before != null && before.key().equals(first.key())) {
            return;
        }
        LiveRoute.Reason replanned = live.replanned();
        String reason =
                (before == null ? "route back, " : "") + (replanned == null ? "not re-planned" : replanned.label());
        log(RouteLog.firstChanged(reason + sync, player, before, first, route.size(), plan));
        loggedFirst = first;
    }

    private void log(String text) {
        String line = routeLog.take(text, System.currentTimeMillis());
        if (line != null) {
            LOG.info(line);
        }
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
        return "Synced: " + route.size() + " open stops, " + session.watchers() + " other devices online.";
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

    /** Ticks off the stops the player has stayed at long enough ({@link ArrivalTimer}), any open stop of the cart. */
    private void tickOff(Map<String, JsonElement> cart, Set<String> collected, Position player) {
        List<Stop> bought = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : cart.entrySet()) {
            Stop stop = Stop.fromCart(entry.getKey(), entry.getValue());
            if (stop != null && stop.quantity() > 0) {
                bought.add(stop);
            }
        }
        List<Entry> ops = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Stop stop : arrivals.update(bought, collected, player, now)) {
            log(RouteLog.tickedOff(stop, player, arrivals.dwell(stop.key(), now)));
            ops.add(new Entry("progress", stop.key(), new JsonPrimitive(true)));
            say.accept("✔ " + RouteText.describe(stop));
        }
        change(ops);
    }

    /** How long the player still has to stay at a stop to reach it, in milliseconds; {@code -1} when not there. */
    public long arrivalLeft(Stop stop) {
        return arrivals.remaining(stop.key(), System.currentTimeMillis());
    }

    private void change(List<Entry> ops) {
        session.change(ops).ifPresent(connection::send);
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
        config.unpair();
        config.save();
        clearRoute("unpaired");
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
