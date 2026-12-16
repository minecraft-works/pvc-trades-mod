package com.minecraftworks.pvctrades.sync;

import java.util.Objects;
import java.util.Optional;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * When to send the player's position ({@code presence}, docs/sync-protocol.md): only while a web page
 * watches, the whole position each time, when it moved half a block, turned {@link #TURN_DEGREES},
 * changed world, started moving another way ({@code travel}) or looks at another shop ({@code look}), at
 * most every {@link #MIN_INTERVAL_MS}, and every {@link #CHECK_IN_MS} while standing still so the page
 * knows the game is still there. The speed alone never makes one due, but goes with every one. A page
 * that starts watching gets one at once; leaving says {@link #gone}. Not thread-safe: use it from the
 * client thread.
 */
public final class PresenceThrottle {
    /** The server drops a device's presence faster than this (four a second). */
    public static final long MIN_INTERVAL_MS = 250;
    /** Standing still, the position is sent again this often. */
    public static final long CHECK_IN_MS = 5000;
    /** Moving this far (blocks) is worth a new position. */
    static final double MOVE_BLOCKS = 0.5;
    /** Turning this far (degrees) is worth a new position: the web points the player's view beam. */
    static final double TURN_DEGREES = 10;
    /** The longest player name the server accepts in {@code presence}; a longer one is never sent. */
    public static final int MAX_PLAYER_CHARS = 16;

    private static final double FULL_TURN = 360;
    private static final double HALF_TURN = 180;
    private static final double ROUND = 100;
    private static final double SPEED_ROUND = 10;

    /**
     * What a presence tells.
     *
     * @param player the player's name
     * @param place where the player is
     * @param yaw where the player looks, Minecraft's yaw in degrees
     * @param travel how the player moves; {@code null} when not known
     * @param speed horizontal blocks a second ({@link SpeedMeter}); {@code null} when not known
     * @param look the place of the shop the player looks at, as the shop deals give it; {@code null} for none
     */
    public record Presence(
            String player,
            Position place,
            double yaw,
            @Nullable Travel travel,
            @Nullable Double speed,
            @Nullable Position look) {}

    private record Sent(
            Position place,
            double yaw,
            @Nullable Travel travel,
            @Nullable Position look,
            long at) {}

    private @Nullable Sent last;

    /**
     * The presence message to send now, if any.
     *
     * @param watchers the other devices connected (web pages); nothing is sent without any
     * @param now the time (ms)
     */
    public Optional<String> next(Presence presence, int watchers, long now) {
        Sent previous = last;
        if (watchers <= 0 || !isSendable(presence.player())) {
            // A page that starts watching gets the position at once
            last = null;
            return Optional.empty();
        }
        if (previous != null && !isDue(previous, presence, now)) {
            return Optional.empty();
        }
        double turned = normalize(presence.yaw());
        last = new Sent(presence.place(), turned, presence.travel(), presence.look(), now);
        return Optional.of(message(presence, turned));
    }

    /**
     * The presence that says the player left the trade server, if a page watches: {@code { type, player, gone: true
     * }}. The next position afterwards goes at once.
     *
     * @param player the player's name
     * @param watchers the other devices connected (web pages)
     */
    public Optional<String> gone(String player, int watchers) {
        last = null;
        if (watchers <= 0 || !isSendable(player)) {
            return Optional.empty();
        }
        JsonObject message = new JsonObject();
        message.addProperty("type", "presence");
        message.addProperty("player", player);
        message.addProperty("gone", true);
        return Optional.of(message.toString());
    }

    /** Forgets what was sent: the next position goes at once (a new connection). */
    public void reset() {
        last = null;
    }

    private static boolean isSendable(String player) {
        return !player.isEmpty() && player.length() <= MAX_PLAYER_CHARS;
    }

    private static boolean isDue(Sent previous, Presence presence, long now) {
        long since = now - previous.at();
        if (since < MIN_INTERVAL_MS) {
            return false;
        }
        Position place = presence.place();
        if (since >= CHECK_IN_MS
                || !previous.place().world().equals(place.world())
                || previous.travel() != presence.travel()
                || !Objects.equals(previous.look(), presence.look())) {
            return true;
        }
        Position before = previous.place();
        double moved = Math.sqrt(Math.pow(place.x() - before.x(), 2)
                + Math.pow(place.y() - before.y(), 2)
                + Math.pow(place.z() - before.z(), 2));
        return moved >= MOVE_BLOCKS || Math.abs(normalize(presence.yaw() - previous.yaw())) >= TURN_DEGREES;
    }

    /** An angle in degrees, from −180 to 180. */
    private static double normalize(double degrees) {
        double turned = degrees % FULL_TURN;
        if (turned > HALF_TURN) {
            return turned - FULL_TURN;
        }
        return turned <= -HALF_TURN ? turned + FULL_TURN : turned;
    }

    private static String message(Presence presence, double yaw) {
        Position place = presence.place();
        JsonObject message = new JsonObject();
        message.addProperty("type", "presence");
        message.addProperty("player", presence.player());
        message.addProperty("x", round(place.x()));
        message.addProperty("y", round(place.y()));
        message.addProperty("z", round(place.z()));
        message.addProperty("world", place.world());
        message.addProperty("yaw", round(yaw));
        Travel travel = presence.travel();
        if (travel != null) {
            message.addProperty("travel", travel.id());
        }
        Double speed = presence.speed();
        if (speed != null && !speed.isNaN()) {
            double clamped = Math.clamp(speed, 0, SpeedMeter.MAX_SPEED);
            message.addProperty("speed", Math.round(clamped * SPEED_ROUND) / SPEED_ROUND);
        }
        Position look = presence.look();
        if (look != null) {
            JsonObject shop = new JsonObject();
            shop.addProperty("x", (long) Math.floor(look.x()));
            shop.addProperty("y", (long) Math.floor(look.y()));
            shop.addProperty("z", (long) Math.floor(look.z()));
            shop.addProperty("world", look.world());
            message.add("look", shop);
        }
        return message.toString();
    }

    private static double round(double value) {
        return Math.round(value * ROUND) / ROUND;
    }
}
