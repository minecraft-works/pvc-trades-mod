package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class RouteTextTest {
    private static final Position ORIGIN = new Position(0, 64, 0, Position.OVERWORLD);

    @Test
    void describesAStopInTheWebsWording() {
        Stop stop = Stop.fromCart("k", Examples.json("value-cart").get("v"));
        assertEquals("2× Elytra from Ann", RouteText.describe(stop));
        assertEquals("-40, 70, 15 in the Nether", RouteText.location(new Position(-40, 70, 15.9, Position.NETHER)));
        assertEquals("1, 2, -4", RouteText.location(new Position(1.5, 2, -3.5, Position.OVERWORLD)));
    }

    @Test
    void pointsRelativeToWhereThePlayerLooks() {
        Position south = new Position(0, 64, 10, Position.OVERWORLD);
        Position east = new Position(10, 64, 0, Position.OVERWORLD);
        // Yaw 0 looks south; east is then on the left
        assertEquals("↑", RouteText.arrow(ORIGIN, south, 0));
        assertEquals("←", RouteText.arrow(ORIGIN, east, 0));
        // Yaw -90 looks east
        assertEquals("↑", RouteText.arrow(ORIGIN, east, -90));
        assertEquals("→", RouteText.arrow(ORIGIN, south, -90));
    }

    @Test
    void distances() {
        assertEquals("350 m", RouteText.distance(349.6));
        assertEquals("1.2 km", RouteText.distance(1234));
    }

    @Test
    void placesAcrossWorlds() {
        Position nether = new Position(-40, 70, 15, Position.NETHER);
        assertEquals(new Position(-320, 70, 120, Position.OVERWORLD), nether.in(Position.OVERWORLD));
        assertEquals(nether, nether.in(Position.OVERWORLD).in(Position.NETHER));
        assertNull(nether.in(Position.END));
        assertEquals(Math.hypot(320, 120), nether.distanceTo(ORIGIN), 1e-9);
    }
}
