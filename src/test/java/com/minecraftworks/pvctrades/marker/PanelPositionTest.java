package com.minecraftworks.pvctrades.marker;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

class PanelPositionTest {
    @Test
    void placesThePanelInItsCornerOrAThirdDown() {
        assertArrayEquals(new int[] {4, 100}, PanelPosition.LEFT.place(600, 360, 120, 60, 4));
        assertArrayEquals(new int[] {4, 4}, PanelPosition.TOP_LEFT.place(600, 360, 120, 60, 4));
        assertArrayEquals(new int[] {476, 4}, PanelPosition.TOP_RIGHT.place(600, 360, 120, 60, 4));
        assertArrayEquals(new int[] {476, 100}, PanelPosition.RIGHT.place(600, 360, 120, 60, 4));
    }

    @Test
    void aTallPanelStaysOnTheScreen() {
        assertArrayEquals(new int[] {4, 4}, PanelPosition.LEFT.place(600, 100, 120, 200, 4));
    }
}
