package com.minecraftworks.pvctrades.bookmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BookmarkBarTest {
    @Test
    void computesRelativeYawInMinecraftCoordinates() {
        // Looking south (yaw 0 = +Z): target straight south -> 0°
        assertEquals(0.0, BookmarkBar.relativeYaw(0, 0, 0, 0, 100), 0.1);
        // Target to the right (west = -X, yaw 90) -> +90°
        assertEquals(90.0, BookmarkBar.relativeYaw(0, 0, 0, -100, 0), 0.1);
        // Target to the left (east = +X, yaw -90) -> -90°
        assertEquals(-90.0, BookmarkBar.relativeYaw(0, 0, 0, 100, 0), 0.1);
        // Target straight behind (north = -Z) -> 180°
        assertEquals(180.0, Math.abs(BookmarkBar.relativeYaw(0, 0, 0, 0, -100)), 0.1);
    }

    @Test
    void mapsBearingToCenteredBarAndClampsBeyondNinetyDegrees() {
        int center = BookmarkBar.barX(0, 400);
        int right = BookmarkBar.barX(90, 400);
        int left = BookmarkBar.barX(-90, 400);
        assertEquals(200, center);
        assertTrue(right > center && right < 400);
        assertTrue(left < center && left > 0);
        assertEquals(right, BookmarkBar.barX(150, 400));
        assertEquals(left, BookmarkBar.barX(-150, 400));
    }
}
