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
    }

    @Test
    void shortensAStopForThePanel() {
        Stop two = Stop.fromCart("k", Examples.json("value-cart").get("v"));
        assertEquals("2× Elytra · Ann", RouteText.compact(two));
        Stop one = new Stop("k", 1, ORIGIN, "Red mushroom", 1, java.util.List.of(), null, null);
        assertEquals("Red mushroom", RouteText.compact(one));
        assertEquals("Nether", RouteText.worldName(Position.NETHER));
        assertEquals("Overworld", RouteText.worldName(Position.OVERWORLD));
        assertEquals("End", RouteText.worldName(Position.END));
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
