package com.minecraftworks.pvctrades.route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;

class RouteTextTest {
    private static final Position ORIGIN = new Position(0, 64, 0, Position.OVERWORLD);

    @Test
    void wordsAStopAsTheWebCartDoes() {
        // The example cart entry: 2 trades of 1 Elytra for 32 Diamond at Ann's shop Wings
        Stop two = Stop.fromCart("k", Examples.json("value-cart").get("v"));
        assertEquals("1× Elytra ← 32× Diamond · Wings", RouteText.compact(two));
        assertEquals("×2", RouteText.count(two));
        assertEquals("1× Elytra from Ann (×2)", RouteText.describe(two));
        Stop box = new Stop(
                "k",
                1,
                ORIGIN,
                "Emerald block",
                1728,
                List.of(new Stop.Cost("Diamond block", 7)),
                null,
                ".xEndKnightx");
        assertEquals("1728× Emerald block ← 7× Diamond block · .xEndKnightx", RouteText.compact(box));
        assertEquals("1728× Emerald block from .xEndKnightx", RouteText.describe(box));
        Stop twoCosts = new Stop(
                "k",
                3,
                ORIGIN,
                "Book",
                1,
                List.of(new Stop.Cost("Emerald", 2), new Stop.Cost("Leather", 1)),
                null,
                null);
        assertEquals("1× Book ← 2× Emerald + 1× Leather", RouteText.compact(twoCosts));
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
