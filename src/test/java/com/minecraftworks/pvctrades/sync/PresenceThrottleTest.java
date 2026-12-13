package com.minecraftworks.pvctrades.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.Position;

class PresenceThrottleTest {
    private static final Position HERE = new Position(10.5, 64, -3, Position.OVERWORLD);

    private static Position at(double x, double z) {
        return new Position(x, 64, z, Position.OVERWORLD);
    }

    @Test
    void sendsTheWholePositionInTheProtocolsShape() {
        String sent = new PresenceThrottle().next("Steve", HERE, 90, 1, 0).orElseThrow();
        JsonObject message = JsonParser.parseString(sent).getAsJsonObject();
        JsonObject example = Examples.json("client-presence");

        assertEquals(example.keySet(), message.keySet());
        assertEquals("presence", message.get("type").getAsString());
        assertEquals(10.5, message.get("x").getAsDouble());
        assertEquals("overworld", message.get("world").getAsString());
        assertEquals(90, message.get("yaw").getAsDouble());
        Contracts.assertValidClientMessage(sent);
    }

    @Test
    void theLongestNameAndAnyPlaceFollowTheSchema() {
        String name = "A".repeat(PresenceThrottle.MAX_PLAYER_CHARS);
        Position nether = new Position(-29_999_999.987, -64, 1e-9, Position.NETHER);

        Contracts.assertValidClientMessage(
                new PresenceThrottle().next(name, nether, -721.5, 3, 0).orElseThrow());
    }

    @Test
    void sendsNothingWhileNoPageWatchesAndAtOnceWhenOneStarts() {
        PresenceThrottle throttle = new PresenceThrottle();
        assertTrue(throttle.next("Steve", HERE, 0, 1, 0).isPresent());

        assertFalse(throttle.next("Steve", at(50, 50), 0, 0, 1000).isPresent());
        assertTrue(throttle.next("Steve", at(50, 50), 0, 1, 1100).isPresent());
    }

    @Test
    void sendsOnMovingOrTurningAtMostFourTimesASecond() {
        PresenceThrottle throttle = new PresenceThrottle();
        throttle.next("Steve", at(0, 0), 0, 1, 0);

        assertFalse(throttle.next("Steve", at(3, 0), 0, 1, 100).isPresent(), "too soon");
        assertFalse(throttle.next("Steve", at(0.2, 0), 5, 1, 300).isPresent(), "barely moved or turned");
        assertTrue(throttle.next("Steve", at(0.6, 0), 0, 1, 300).isPresent(), "moved half a block");
        assertTrue(throttle.next("Steve", at(0.6, 0), 15, 1, 600).isPresent(), "turned");
        assertTrue(throttle.next("Steve", at(0.6, 0), 190, 1, 900).isPresent(), "turned round, past 180");
        assertFalse(throttle.next("Steve", at(0.6, 0), -170, 1, 1200).isPresent(), "190 is −170");
        assertTrue(throttle.next("Steve", new Position(0.6, 64, 0, Position.NETHER), 10, 1, 1500)
                .isPresent());
    }

    @Test
    void checksInEveryFiveSecondsWhileStandingStill() {
        PresenceThrottle throttle = new PresenceThrottle();
        throttle.next("Steve", HERE, 0, 1, 0);

        assertFalse(throttle.next("Steve", HERE, 0, 1, PresenceThrottle.CHECK_IN_MS - 1)
                .isPresent());
        assertTrue(
                throttle.next("Steve", HERE, 0, 1, PresenceThrottle.CHECK_IN_MS).isPresent());
    }

    @Test
    void sendsAtOnceAfterAResetAndNeverForANameTheServerWouldRefuse() {
        PresenceThrottle throttle = new PresenceThrottle();
        throttle.next("Steve", HERE, 0, 1, 0);
        throttle.reset();

        assertTrue(throttle.next("Steve", HERE, 0, 1, 10).isPresent());
        assertFalse(new PresenceThrottle().next("", HERE, 0, 1, 0).isPresent());
        assertFalse(new PresenceThrottle()
                .next("A".repeat(PresenceThrottle.MAX_PLAYER_CHARS + 1), HERE, 0, 1, 0)
                .isPresent());
    }
}
