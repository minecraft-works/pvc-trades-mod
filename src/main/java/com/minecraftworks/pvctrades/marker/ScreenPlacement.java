package com.minecraftworks.pvctrades.marker;

/**
 * Where a world marker goes on the screen: at the point when it is in view, else at the
 * screen's edge in its direction (behind the camera: the side it is on, straight behind: down).
 *
 * @param x        GUI x of the marker
 * @param y        GUI y of the marker
 * @param onScreen whether the point itself is in view (else the marker is at the edge)
 * @param angle    for an edge marker, the direction to the point on the screen in radians
 *                 (0 is right, π/2 is down)
 */
public record ScreenPlacement(double x, double y, boolean onScreen, double angle) {
    private static final String[] ARROWS = {"→", "↘", "↓", "↙", "←", "↖", "↑", "↗"};

    /** In front of the camera only when this far forward per block away (the cosine of 89.94°). */
    private static final double IN_FRONT = 1e-3;
    /** Behind the camera, a point this close to straight behind (the sine of 10°) is down: turn round. */
    private static final double STRAIGHT_BEHIND = Math.sin(Math.toRadians(10));

    /**
     * A point's offset from the camera along the camera's own axes, in blocks.
     *
     * @param right   towards the screen's right
     * @param up      towards the screen's top
     * @param forward the way the camera looks
     */
    public record View(double right, double up, double forward) {
        /** Whether the point is in front of the camera, where the projection shows it as it is. */
        public boolean inFront() {
            return forward > IN_FRONT * length();
        }

        private double length() {
            return Math.sqrt(right * right + up * up + forward * forward);
        }
    }

    /**
     * Places a point on a GUI of the given size. Whether it is behind the camera comes from
     * {@code view}, never from the projection's depth: its range depends on the graphics
     * backend (Minecraft 26.x projects with reversed depth, from 0 to 1 on some, where a point
     * behind the camera gets a depth in range and mirrored x and y that look on screen).
     *
     * @param view   the point's offset from the camera in the camera's axes
     * @param ndcX   the projected point's x (-1 left to 1 right), used only in front of the camera
     * @param ndcY   the projected point's y (-1 bottom to 1 top), used only in front of the camera
     * @param margin how far from the screen's edge an edge marker stays
     */
    public static ScreenPlacement place(View view, double ndcX, double ndcY, int width, int height, int margin) {
        if (view.inFront()) {
            if (Math.abs(ndcX) <= 1 && Math.abs(ndcY) <= 1) {
                return new ScreenPlacement((ndcX + 1) / 2 * width, (1 - ndcY) / 2 * height, true, 0);
            }
            return edge(ndcX, -ndcY, width, height, margin);
        }
        // Behind: towards the side it is on, across the screen's plane
        double dx = view.right();
        double dy = -view.up();
        if (Math.hypot(dx, dy) <= STRAIGHT_BEHIND * view.length()) {
            dx = 0;
            dy = 1;
        }
        return edge(dx, dy, width, height, margin);
    }

    /** A marker at the screen's edge in a direction from its centre (dy down). */
    private static ScreenPlacement edge(double dx, double dy, int width, int height, int margin) {
        double halfWidth = width / 2.0 - margin;
        double halfHeight = height / 2.0 - margin;
        double scale = Math.min(
                dx == 0 ? Double.MAX_VALUE : halfWidth / Math.abs(dx),
                dy == 0 ? Double.MAX_VALUE : halfHeight / Math.abs(dy));
        return new ScreenPlacement(width / 2.0 + dx * scale, height / 2.0 + dy * scale, false, Math.atan2(dy, dx));
    }

    /**
     * A point in the same direction from the camera, at most {@code reach} blocks away. It is
     * on the same spot of the screen, but inside the view's far plane: a point beyond it (a
     * stop a kilometre away) projects as if it were behind the camera.
     *
     * @return the offset from the camera, {x, y, z}
     */
    public static double[] withinReach(double dx, double dy, double dz, double reach) {
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double scale = length > reach ? reach / length : 1;
        return new double[] {dx * scale, dy * scale, dz * scale};
    }

    /** An arrow for an edge marker's direction, e.g. "←". */
    public String arrow() {
        int index = (int) Math.round(angle / (Math.PI / 4));
        return ARROWS[Math.floorMod(index, ARROWS.length)];
    }
}
