package com.minecraftworks.pvctrades.marker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScreenPlacementTest {
    private static final int WIDTH = 400;
    private static final int HEIGHT = 200;
    private static final int MARGIN = 10;
    private static final ScreenPlacement.View AHEAD = new ScreenPlacement.View(0, 0, 10);

    /** A point level with the camera, this many degrees to its left (negative: right), 1.9 km away. */
    private static ScreenPlacement.View level(double degreesLeft) {
        double angle = Math.toRadians(degreesLeft);
        return new ScreenPlacement.View(-Math.sin(angle) * 1900, 0, Math.cos(angle) * 1900);
    }

    /** Where a perspective projection of this vertical field of view puts a point in front. */
    private static ScreenPlacement project(ScreenPlacement.View view, double fovDegrees) {
        double focal = 1 / Math.tan(Math.toRadians(fovDegrees) / 2);
        double aspect = (double) WIDTH / HEIGHT;
        return ScreenPlacement.place(
                view,
                view.right() / view.forward() * focal / aspect,
                view.up() / view.forward() * focal,
                WIDTH,
                HEIGHT,
                MARGIN);
    }

    @Test
    void aPointInViewIsAtItsScreenPosition() {
        ScreenPlacement centre = ScreenPlacement.place(AHEAD, 0, 0, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement topLeft = ScreenPlacement.place(AHEAD, -1, 1, WIDTH, HEIGHT, MARGIN);

        assertTrue(centre.onScreen());
        assertEquals(200, centre.x(), 1e-9);
        assertEquals(100, centre.y(), 1e-9);
        assertEquals(0, topLeft.x(), 1e-9);
        assertEquals(0, topLeft.y(), 1e-9);
    }

    @Test
    void aPointBesideTheViewIsAtTheEdgeTowardsIt() {
        ScreenPlacement right = ScreenPlacement.place(AHEAD, 3, 0, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement below = ScreenPlacement.place(AHEAD, 0, -2, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement justLeft = ScreenPlacement.place(AHEAD, -1.05, 0.2, WIDTH, HEIGHT, MARGIN);

        assertFalse(right.onScreen());
        assertEquals(WIDTH - MARGIN, right.x(), 1e-9);
        assertEquals(100, right.y(), 1e-9);
        assertEquals("→", right.arrow());
        assertEquals(HEIGHT - MARGIN, below.y(), 1e-9);
        assertEquals("↓", below.arrow());
        assertFalse(justLeft.onScreen());
        assertEquals(MARGIN, justLeft.x(), 1e-9);
        assertEquals("←", justLeft.arrow());
    }

    @Test
    void aPointBehindTheCameraIsAtTheEdgeOfItsSideWhateverTheProjectionSays() {
        // 127° to the left: a reversed-depth projection mirrors it to the right, inside the view
        ScreenPlacement behindLeft = ScreenPlacement.place(level(127), 0.8, 0, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement behindRight = ScreenPlacement.place(level(-127), -0.8, 0, WIDTH, HEIGHT, MARGIN);

        assertFalse(behindLeft.onScreen());
        assertEquals(MARGIN, behindLeft.x(), 1e-9);
        assertEquals(100, behindLeft.y(), 1e-9);
        assertEquals("←", behindLeft.arrow());
        assertFalse(behindRight.onScreen());
        assertEquals(WIDTH - MARGIN, behindRight.x(), 1e-9);
        assertEquals("→", behindRight.arrow());
    }

    @Test
    void aPointBesideTheCameraIsNeverOnScreen() {
        ScreenPlacement beside = ScreenPlacement.place(level(90), 0, 0, WIDTH, HEIGHT, MARGIN);

        assertFalse(beside.onScreen());
        assertEquals("←", beside.arrow());
    }

    @Test
    void straightBehindIsDownAndStaysThere() {
        ScreenPlacement straight = ScreenPlacement.place(level(180), 0, 0, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement aLittleLeft = ScreenPlacement.place(level(176), -0.3, 0, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement aLittleRightAndUp =
                ScreenPlacement.place(new ScreenPlacement.View(30, 40, -1900), 0.3, 0.1, WIDTH, HEIGHT, MARGIN);
        ScreenPlacement atTheCamera =
                ScreenPlacement.place(new ScreenPlacement.View(0, 0, 0), 0, 0, WIDTH, HEIGHT, MARGIN);

        for (ScreenPlacement placement :
                new ScreenPlacement[] {straight, aLittleLeft, aLittleRightAndUp, atTheCamera}) {
            assertFalse(placement.onScreen());
            assertEquals("↓", placement.arrow());
            assertEquals(WIDTH / 2.0, placement.x(), 1e-9);
            assertEquals(HEIGHT - MARGIN, placement.y(), 1e-9);
        }
    }

    @Test
    void aWideFieldOfViewStillEndsAtTheCameraPlane() {
        // 130° vertically on a 2:1 screen shows about 153° across: 70° left is in view, 100° is not
        ScreenPlacement inView = project(level(70), 130);
        ScreenPlacement behind = ScreenPlacement.place(level(100), 0.9, 0, WIDTH, HEIGHT, MARGIN);

        assertTrue(inView.onScreen());
        assertTrue(inView.x() < WIDTH / 2.0);
        assertFalse(behind.onScreen());
        assertEquals(MARGIN, behind.x(), 1e-9);
        assertEquals("←", behind.arrow());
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
        assertEquals(
                "↗", ScreenPlacement.place(AHEAD, 2, 2, WIDTH, WIDTH, MARGIN).arrow());
        assertEquals(
                "↙", ScreenPlacement.place(AHEAD, -2, -2, WIDTH, WIDTH, MARGIN).arrow());
    }
}
