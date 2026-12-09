package com.minecraftworks.pvctrades.marker;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class PanelPositionTest {
    @Test
    void placesThePanelAnywhereBetweenTheEdges() {
        assertArrayEquals(new int[] {4, 4}, new PanelPosition(0, 0).place(600, 360, 120, 60, 4));
        assertArrayEquals(new int[] {476, 296}, new PanelPosition(100, 100).place(600, 360, 120, 60, 4));
        assertArrayEquals(new int[] {240, 150}, new PanelPosition(50, 50).place(600, 360, 120, 60, 4));
        assertArrayEquals(new int[] {4, 100}, PanelPosition.DEFAULT.place(600, 360, 120, 60, 4));
    }

    @Test
    void aPanelLargerThanTheScreenStaysAtTheTopLeft() {
        assertArrayEquals(new int[] {4, 4}, new PanelPosition(100, 100).place(100, 100, 120, 200, 4));
    }

    @Test
    void keepsPercentagesWithinTheScreen() {
        assertEquals(new PanelPosition(0, 100), new PanelPosition(-5, 250));
    }

    @Test
    void readsThePositionsOlderConfigsNamed() {
        assertEquals(PanelPosition.DEFAULT, PanelPosition.named("LEFT"));
        assertEquals(new PanelPosition(0, 0), PanelPosition.named("TOP_LEFT"));
        assertEquals(new PanelPosition(100, 0), PanelPosition.named("TOP_RIGHT"));
        assertEquals(new PanelPosition(100, 33), PanelPosition.named("RIGHT"));
        assertNull(PanelPosition.named("CENTRE"));
    }
}
