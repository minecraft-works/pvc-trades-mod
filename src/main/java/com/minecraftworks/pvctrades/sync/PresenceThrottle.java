package com.minecraftworks.pvctrades.sync;

import java.util.Optional;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * When to send the player's position ({@code presence}, docs/sync-protocol.md): only while a web page
 * watches, the whole position each time, when it moved half a block, turned {@link #TURN_DEGREES} or
 * changed world, at most every {@link #MIN_INTERVAL_MS}, and every {@link #CHECK_IN_MS} while standing
 * still so the page knows the game is still there. A page that starts watching gets one at once. Not
 * thread-safe: use it from the client thread.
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

    private record Sent(Position place, double yaw, long at) {}

    private @Nullable Sent last;

    /**
     * The presence message to send now, if any.
     *
     * @param player the player's name
     * @param place where the player is
     * @param yaw where the player looks, Minecraft's yaw in degrees
     * @param watchers the other devices connected (web pages); nothing is sent without any
     * @param now the time (ms)
     */
    public Optional<String> next(String player, Position place, double yaw, int watchers, long now) {
        Sent previous = last;
        if (watchers <= 0 || player.isEmpty() || player.length() > MAX_PLAYER_CHARS) {
            // A page that starts watching gets the position at once
            last = null;
            return Optional.empty();
        }
        if (previous != null && !isDue(previous, place, yaw, now)) {
            return Optional.empty();
        }
        double turned = normalize(yaw);
        last = new Sent(place, turned, now);
        return Optional.of(message(player, place, turned));
    }

    /** Forgets what was sent: the next position goes at once (a new connection). */
    public void reset() {
        last = null;
    }

    private static boolean isDue(Sent previous, Position place, double yaw, long now) {
        long since = now - previous.at();
        if (since < MIN_INTERVAL_MS) {
            return false;
        }
        if (since >= CHECK_IN_MS || !previous.place().world().equals(place.world())) {
            return true;
        }
        Position before = previous.place();
        double moved = Math.sqrt(Math.pow(place.x() - before.x(), 2)
                + Math.pow(place.y() - before.y(), 2)
                + Math.pow(place.z() - before.z(), 2));
        return moved >= MOVE_BLOCKS || Math.abs(normalize(yaw - previous.yaw())) >= TURN_DEGREES;
    }

    /** An angle in degrees, from −180 to 180. */
    private static double normalize(double degrees) {
        double turned = degrees % FULL_TURN;
        if (turned > HALF_TURN) {
            return turned - FULL_TURN;
        }
        return turned <= -HALF_TURN ? turned + FULL_TURN : turned;
    }

    private static String message(String player, Position place, double yaw) {
        JsonObject message = new JsonObject();
        message.addProperty("type", "presence");
        message.addProperty("player", player);
        message.addProperty("x", round(place.x()));
        message.addProperty("y", round(place.y()));
        message.addProperty("z", round(place.z()));
        message.addProperty("world", place.world());
        message.addProperty("yaw", round(yaw));
        return message.toString();
    }

    private static double round(double value) {
        return Math.round(value * ROUND) / ROUND;
    }
}
