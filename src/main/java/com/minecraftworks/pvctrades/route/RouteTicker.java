package com.minecraftworks.pvctrades.route;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import org.jspecify.annotations.Nullable;

/**
 * The route the player follows and its tick-off, without the game or the network: plans the open stops
 * ({@link LiveRoute}), reaches the stops the player stays at ({@link ArrivalTimer}, once a visit), and says what
 * happened in the chat and the game log ({@link RouteLog}). The caller reads the synced collections, carries out the
 * {@link Update} and marks the stops reached as collected. Used on one thread.
 */
public final class RouteTicker {
    /**
     * What one {@link #update} did.
     *
     * @param log the game log's lines, in order and already rate limited
     * @param chat the chat's lines, in order
     * @param reached the keys of the stops reached now: to set in the {@code progress} collection
     */
    public record Update(List<String> log, List<String> chat, List<String> reached) {
        public Update {
            log = List.copyOf(log);
            chat = List.copyOf(chat);
            reached = List.copyOf(reached);
        }
    }

    private final LiveRoute live = new LiveRoute();
    private final ArrivalTimer arrivals = new ArrivalTimer();
    private final RouteLog routeLog = new RouteLog();
    private List<Stop> route = List.of();
    private RoutePlan.Mode mode = RoutePlan.Mode.DYNAMIC;
    /** The next stop last written to the game log, {@code null} while the route is empty. */
    private @Nullable Stop loggedFirst;

    private int loggedOpen;

    /**
     * Plans the route again when needed and, when connected, reaches the stops the player stayed at long enough (any
     * open stop of the cart) and says when a route appears.
     *
     * @param cart the {@code cart} collection, in its order
     * @param collected the keys of the {@code progress} collection
     * @param plan the {@code route.plan} value
     * @param player where the player is
     * @param connected whether the sync session is ready: nothing is ticked off before
     * @param now the client's clock, in milliseconds
     */
    public Update update(
            Map<String, JsonElement> cart,
            Set<String> collected,
            RoutePlan plan,
            Position player,
            boolean connected,
            long now) {
        List<String> log = new ArrayList<>();
        List<Stop> previous = route;
        mode = plan.mode();
        route = live.update(cart, plan, collected, player);
        followFirst(log, player, plan, cart.size(), collected.size(), connected, now);
        if (!connected) {
            return new Update(log, List.of(), List.of());
        }
        List<String> chat = new ArrayList<>();
        if (previous.isEmpty() && !route.isEmpty()) {
            chat.add("Route: " + route.size() + (route.size() == 1 ? " stop" : " stops") + ". First: "
                    + RouteText.firstStop(route.getFirst()));
        }
        List<String> reached = new ArrayList<>();
        for (Stop stop : arrivals.update(bought(cart), collected, player, now)) {
            add(log, RouteLog.tickedOff(stop, player, arrivals.dwell(stop.key(), now)), now);
            reached.add(stop.key());
            chat.add("✔ " + RouteText.describe(stop));
        }
        return new Update(log, chat, reached);
    }

    /**
     * Forgets the route (the visits stay, see {@link #forgetVisits}): the next update plans afresh.
     *
     * @param why why it went, for the game log
     * @return the game log's lines
     */
    public List<String> clear(String why, long now) {
        List<String> log = new ArrayList<>();
        if (loggedFirst != null) {
            add(log, RouteLog.emptied(why, loggedOpen), now);
            loggedFirst = null;
        }
        live.clear();
        route = List.of();
        mode = RoutePlan.Mode.DYNAMIC;
        return log;
    }

    /** Forgets every visit, e.g. when the player leaves the server: a stop is reached again only after a new stay. */
    public void forgetVisits() {
        arrivals.clear();
    }

    /** A line for the game log about the route, {@code null} when the window's lines are used up ({@link RouteLog}). */
    public @Nullable String note(String text, long now) {
        return routeLog.take(text, now);
    }

    /** The open stops in visiting order, as last planned. */
    public List<Stop> route() {
        return route;
    }

    /** How the route is ordered, as last planned. */
    public RoutePlan.Mode mode() {
        return mode;
    }

    /** How long the player still has to stay at a stop to reach it, in milliseconds; {@code -1} when not there. */
    public long arrivalLeft(Stop stop, long now) {
        return arrivals.remaining(stop.key(), now);
    }

    /**
     * The plan in another mode, planned now. Switching to static keeps the route shown now: the collected stops first,
     * then the open ones in the order shown ({@link RoutePlan#frozen}).
     *
     * @param plan the {@code route.plan} value
     * @param next the mode to switch to
     * @param cartKeys the cart's keys, in its order
     * @param collected the keys of the {@code progress} collection
     */
    public RoutePlan switched(
            RoutePlan plan, RoutePlan.Mode next, Collection<String> cartKeys, Set<String> collected, long now) {
        if (next == RoutePlan.Mode.STATIC) {
            List<String> shown = route.stream().map(Stop::key).toList();
            return plan.frozen(cartKeys, collected, shown, now);
        }
        return plan.withMode(next, now);
    }

    /** Writes to the game log when the route's next stop changes, and when the route goes empty or comes back. */
    private void followFirst(
            List<String> log,
            Position player,
            RoutePlan plan,
            int cartEntries,
            int collected,
            boolean connected,
            long now) {
        Stop before = loggedFirst;
        String sync = connected ? "" : ", sync not connected yet";
        if (route.isEmpty()) {
            if (before != null) {
                add(
                        log,
                        RouteLog.emptied(
                                "no open stops: " + cartEntries + " cart entries, " + collected + " collected" + sync,
                                loggedOpen),
                        now);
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
        add(log, RouteLog.firstChanged(reason + sync, player, before, first, route.size(), plan), now);
        loggedFirst = first;
    }

    private void add(List<String> log, String text, long now) {
        String line = routeLog.take(text, now);
        if (line != null) {
            log.add(line);
        }
    }

    /** The cart's stops bought at least once. */
    private static List<Stop> bought(Map<String, JsonElement> cart) {
        List<Stop> stops = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : cart.entrySet()) {
            Stop stop = Stop.fromCart(entry.getKey(), entry.getValue());
            if (stop != null && stop.quantity() > 0) {
                stops.add(stop);
            }
        }
        return stops;
    }
}
