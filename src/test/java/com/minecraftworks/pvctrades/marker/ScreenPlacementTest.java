package com.minecraftworks.pvctrades.marker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScreenPlacementTest {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 200;
    private static final int MARGIN = 10;

    @Test
    void aPointInViewIsAtItsScreenPosition() {
        ScreenPlacement centre = ScreenPlacement.place(0, 0, 0.5, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement topLeft = ScreenPlacement.place(-1, 1, 0.5, WIDTH, HEIGHT, MARGIN);

        assertTrue(centre.onScreen());
        assertEquals(200, centre.x(), 1e-9);
        assertEquals(100, centre.y(), 1e-9);
        assertEquals(0, topLeft.x(), 1e-9);
        assertEquals(0, topLeft.y(), 1e-9);
        assertEquals(0, centre.distanceFromCentre(WIDTH, HEIGHT), 1e-9);
    }

    @Test
    void aPointBesideTheViewIsAtTheEdgeTowardsIt() {
        ScreenPlacement right = ScreenPlacement.place(3, 0, 0.5, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement below = ScreenPlacement.place(0, -2, 0.5, WIDTH, HEIGHT, MARGIN);

        assertFalse(right.onScreen());
        assertEquals(WIDTH - MARGIN, right.x(), 1e-9);
        assertEquals(100, right.y(), 1e-9);
        assertEquals("→", right.arrow());
        assertEquals(HEIGHT - MARGIN, below.y(), 1e-9);
        assertEquals("↓", below.arrow());
    }

    @Test
    void aPointBehindTheCameraIsMirroredToTheEdge() {
        // Behind and to the right, the projection puts it on the left: the marker goes right
        ScreenPlacement behind = ScreenPlacement.place(-0.2, 0, 1.5, WIDTH, HEIGHT, MARGIN);
        // Straight behind: down, the way to turn round
        ScreenPlacement straightBehind = ScreenPlacement.place(0, 0, 1.5, WIDTH, HEIGHT, MARGIN);

        assertFalse(behind.onScreen());
        assertEquals(WIDTH - MARGIN, behind.x(), 1e-9);
        assertEquals("→", behind.arrow());
        assertEquals("↓", straightBehind.arrow());
        assertEquals(HEIGHT - MARGIN, straightBehind.y(), 1e-9);
    }

    @Test
    void farPointsComeWithinReachInTheSameDirection() {
        double[] far = ScreenPlacement.withinReach(1200, -26, 500, 32);
        double[] near = ScreenPlacement.withinReach(3, 1, 4, 32);

        assertEquals(32, Math.sqrt(far[0] * far[0] + far[1] * far[1] + far[2] * far[2]), 1e-9);
        assertEquals(1200 / 500.0, far[0] / far[2], 1e-9);
        assertEquals(-26 / 500.0, far[1] / far[2], 1e-9);
        assertEquals(3, near[0], 1e-9);
        assertEquals(4, near[2], 1e-9);
    }

    @Test
    void edgeArrowsPointDiagonallyToo() {
        assertEquals("↗", ScreenPlacement.place(2, 2, 0.5, WIDTH, WIDTH, MARGIN).arrow());
        assertEquals(
                "↙", ScreenPlacement.place(-2, -2, 0.5, WIDTH, WIDTH, MARGIN).arrow());
    }
}
