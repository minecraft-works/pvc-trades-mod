package com.minecraftworks.pvctrades.client.sync;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RoutePlan;
import com.minecraftworks.pvctrades.route.RouteTicker;
import com.minecraftworks.pvctrades.route.Stop;
import com.minecraftworks.pvctrades.sync.Entry;
import com.minecraftworks.pvctrades.sync.SyncSession;

/**
 * Glue between the sync session and {@link RouteTicker}: hands it the synced cart, progress and plan, and carries out
 * what it says (game log, chat, stops collected). Used on the client thread.
 */
final class RouteController {
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades");

    private final RouteTicker ticker = new RouteTicker();
    private final SyncSession session;
    private final Consumer<String> say;
    private final Consumer<List<Entry>> change;
    /** The {@code route.plan} value last read, and what it says. */
    private @Nullable JsonElement planRead;

    private RoutePlan plan = RoutePlan.NONE;

    /**
     * @param say    shows a line in the chat
     * @param change sends changes to the account
     */
    RouteController(SyncSession session, Consumer<String> say, Consumer<List<Entry>> change) {
        this.session = session;
        this.say = say;
        this.change = change;
    }

    /**
     * Plans the route again when needed (here or on another device the cart, progress or plan changed) and, once the
     * session is ready, ticks off the stops the player reached.
     */
    void tick(Position player) {
        boolean connected = session.isReady();
        RouteTicker.Update update = ticker.update(
                session.collection("cart"),
                session.collection("progress").keySet(),
                plan(),
                player,
                connected,
                System.currentTimeMillis());
        for (String line : update.log()) {
            LOG.info(line);
        }
        for (String line : update.chat()) {
            say.accept(line);
        }
        if (connected) {
            change.accept(update.reached().stream()
                    .map(key -> new Entry("progress", key, new JsonPrimitive(true)))
                    .toList());
        }
    }

    /** Forgets the route; the visits stay. */
    void clear(String why) {
        for (String line : ticker.clear(why, System.currentTimeMillis())) {
            LOG.info(line);
        }
    }

    /** Forgets the route and every visit, e.g. when the player leaves the server. */
    void leave(String why) {
        clear(why);
        ticker.forgetVisits();
    }

    /** Writes a line about the route to the game log, within the route log's limit. */
    void log(String text) {
        String line = ticker.note(text, System.currentTimeMillis());
        if (line != null) {
            LOG.info(line);
        }
    }

    List<Stop> route() {
        return ticker.route();
    }

    RoutePlan.Mode mode() {
        return ticker.mode();
    }

    long arrivalLeft(Stop stop) {
        return ticker.arrivalLeft(stop, System.currentTimeMillis());
    }

    /** The {@code route.plan} value: read again only when it changed (another value: the route reads it every tick). */
    @SuppressWarnings("ReferenceEquality") // on purpose: the sync store replaces a value that changes
    RoutePlan plan() {
        JsonElement value = planValue();
        if (value != planRead) {
            plan = RoutePlan.parse(value);
            planRead = value;
        }
        return plan;
    }

    /** Switches how the route is ordered and tells every device. */
    void switchMode(RoutePlan.Mode mode) {
        Map<String, JsonElement> cart = session.collection("cart");
        Set<String> collected = session.collection("progress").keySet();
        RoutePlan next = ticker.switched(plan(), mode, cart.keySet(), collected, System.currentTimeMillis());
        change.accept(List.of(new Entry("route", "plan", next.toJson(planValue()))));
    }

    private @Nullable JsonElement planValue() {
        return session.collection("route").get("plan");
    }
}
