package com.minecraftworks.pvctrades.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.Position;

class PresenceThrottleTest {
    private static final Position HERE = new Position(10.5, 64, -3, Position.OVERWORLD);
    private static final Position SHOP = new Position(100, 64, 200, Position.OVERWORLD);

    private static Position at(double x, double z) {
        return new Position(x, 64, z, Position.OVERWORLD);
    }

    private static PresenceThrottle.Presence presence(String player, Position place, double yaw) {
        return new PresenceThrottle.Presence(player, place, yaw, null, null, null);
    }

    private static PresenceThrottle.Presence moving(
            Position place, @Nullable Travel travel, @Nullable Double speed, @Nullable Position look) {
        return new PresenceThrottle.Presence("Steve", place, 0, travel, speed, look);
    }

    private static Optional<String> next(PresenceThrottle throttle, Position place, double yaw, long now) {
        return throttle.next(presence("Steve", place, yaw), 1, now);
    }

    private static JsonObject json(String message) {
        return JsonParser.parseString(message).getAsJsonObject();
    }

    @Test
    void sendsTheWholePositionInTheProtocolsShape() {
        String sent = next(new PresenceThrottle(), HERE, 90, 0).orElseThrow();
        JsonObject message = json(sent);
        JsonObject example = Examples.json("client-presence");

        assertEquals(example.keySet(), message.keySet());
        assertEquals("presence", message.get("type").getAsString());
        assertEquals(10.5, message.get("x").getAsDouble());
        assertEquals("overworld", message.get("world").getAsString());
        assertEquals(90, message.get("yaw").getAsDouble());
        Contracts.assertValidClientMessage(sent);
    }

    @Test
    void sendsHowThePlayerTravelsTheirSpeedAndTheShopLookedAtAsTheExample() {
        PresenceThrottle.Presence flying = new PresenceThrottle.Presence(
                "Steve", new Position(101.5, 120, 198.25, Position.OVERWORLD), 92.5, Travel.ELYTRA, 29.46, SHOP);
        String sent = new PresenceThrottle().next(flying, 1, 0).orElseThrow();

        assertEquals(Examples.json("client-presence-travel"), json(sent));
        Contracts.assertValidClientMessage(sent);
    }

    @Test
    void theSpeedIsClampedToTheProtocolsRangeAndTheLookIsTheShopsBlock() {
        Position look = new Position(-3.5, 70.2, 8.9, "World_nether");
        JsonObject fast = json(new PresenceThrottle()
                .next(moving(HERE, Travel.BOAT, 1_000.0, look), 1, 0)
                .orElseThrow());
        JsonObject standing = json(new PresenceThrottle()
                .next(moving(HERE, null, -0.01, null), 1, 0)
                .orElseThrow());

        assertEquals(SpeedMeter.MAX_SPEED, fast.get("speed").getAsDouble());
        assertEquals("boat", fast.get("travel").getAsString());
        assertEquals(json("{\"x\":-4,\"y\":70,\"z\":8,\"world\":\"the_nether\"}"), fast.getAsJsonObject("look"));
        assertEquals(0, standing.get("speed").getAsDouble());
        assertFalse(standing.has("travel") || standing.has("look"));
    }

    @Test
    void anotherWayOfTravelOrShopIsDueAtOnceButTheSpeedAloneNever() {
        PresenceThrottle throttle = new PresenceThrottle();
        throttle.next(moving(HERE, Travel.WALK, 4.0, null), 1, 0);

        assertFalse(throttle.next(moving(HERE, Travel.SWIM, 4.0, null), 1, 100).isPresent(), "too soon");
        assertFalse(throttle.next(moving(HERE, Travel.WALK, 12.0, null), 1, 300).isPresent(), "speed only");
        assertTrue(throttle.next(moving(HERE, Travel.SWIM, 2.0, null), 1, 300).isPresent(), "swims");
        assertTrue(throttle.next(moving(HERE, Travel.SWIM, 2.0, SHOP), 1, 600).isPresent(), "looks at a shop");
        assertFalse(throttle.next(moving(HERE, Travel.SWIM, 2.0, SHOP), 1, 900).isPresent(), "the same shop");
        assertTrue(throttle.next(moving(HERE, Travel.SWIM, 2.0, null), 1, 1200).isPresent(), "no shop now");
        assertTrue(throttle.next(moving(HERE, null, 2.0, null), 1, 1500).isPresent(), "travel unknown");
    }

    @Test
    void saysGoneOnceWhenAPageWatchesAndSendsTheNextPositionAtOnce() {
        PresenceThrottle throttle = new PresenceThrottle();
        next(throttle, HERE, 0, 0);
        String gone = throttle.gone("Steve", 2).orElseThrow();

        assertEquals(Examples.json("client-presence-gone"), json(gone));
        assertTrue(next(throttle, HERE, 0, 10).isPresent());
        assertFalse(throttle.gone("Steve", 0).isPresent(), "no page watches");
        assertFalse(throttle.gone("", 1).isPresent());
    }

    @Test
    void theServersPresencesAreReadAndIgnored() {
        SyncSession session = new SyncSession(() -> 1);
        for (String example : List.of("server-presence", "server-presence-travel", "server-presence-gone")) {
            assertEquals(SyncSession.Reaction.NONE, session.receive(Examples.text(example)), example);
        }
    }

    @Test
    void theLongestNameAndAnyPlaceFollowTheSchema() {
        String name = "A".repeat(PresenceThrottle.MAX_PLAYER_CHARS);
        Position nether = new Position(-29_999_999.987, -64, 1e-9, Position.NETHER);

        Contracts.assertValidClientMessage(new PresenceThrottle()
                .next(presence(name, nether, -721.5), 3, 0)
                .orElseThrow());
    }

    @Test
    void sendsNothingWhileNoPageWatchesAndAtOnceWhenOneStarts() {
        PresenceThrottle throttle = new PresenceThrottle();
        assertTrue(next(throttle, HERE, 0, 0).isPresent());

        assertFalse(throttle.next(presence("Steve", at(50, 50), 0), 0, 1000).isPresent());
        assertTrue(next(throttle, at(50, 50), 0, 1100).isPresent());
    }

    @Test
    void sendsOnMovingOrTurningAtMostFourTimesASecond() {
        PresenceThrottle throttle = new PresenceThrottle();
        next(throttle, at(0, 0), 0, 0);

        assertFalse(next(throttle, at(3, 0), 0, 100).isPresent(), "too soon");
        assertFalse(next(throttle, at(0.2, 0), 5, 300).isPresent(), "barely moved or turned");
        assertTrue(next(throttle, at(0.6, 0), 0, 300).isPresent(), "moved half a block");
        assertTrue(next(throttle, at(0.6, 0), 15, 600).isPresent(), "turned");
        assertTrue(next(throttle, at(0.6, 0), 190, 900).isPresent(), "turned round, past 180");
        assertFalse(next(throttle, at(0.6, 0), -170, 1200).isPresent(), "190 is −170");
        assertTrue(next(throttle, new Position(0.6, 64, 0, Position.NETHER), 10, 1500)
                .isPresent());
    }

    @Test
    void checksInEveryFiveSecondsWhileStandingStill() {
        PresenceThrottle throttle = new PresenceThrottle();
        next(throttle, HERE, 0, 0);

        assertFalse(next(throttle, HERE, 0, PresenceThrottle.CHECK_IN_MS - 1).isPresent());
        assertTrue(next(throttle, HERE, 0, PresenceThrottle.CHECK_IN_MS).isPresent());
    }

    @Test
    void sendsAtOnceAfterAResetAndNeverForANameTheServerWouldRefuse() {
        PresenceThrottle throttle = new PresenceThrottle();
        next(throttle, HERE, 0, 0);
        throttle.reset();

        assertTrue(next(throttle, HERE, 0, 10).isPresent());
        assertFalse(new PresenceThrottle().next(presence("", HERE, 0), 1, 0).isPresent());
        assertFalse(new PresenceThrottle()
                .next(presence("A".repeat(PresenceThrottle.MAX_PLAYER_CHARS + 1), HERE, 0), 1, 0)
                .isPresent());
    }
}
