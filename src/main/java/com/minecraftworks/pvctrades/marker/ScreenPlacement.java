package com.minecraftworks.pvctrades.marker;

/**
 * Where a world marker goes on the screen, from the point's normalized device
 * coordinates (x and y from -1 to 1 across the view, z above 1 behind the camera):
 * at the point when it is in view, else at the screen's edge in its direction.
 *
 * @param x        GUI x of the marker
 * @param y        GUI y of the marker
 * @param onScreen whether the point itself is in view (else the marker is at the edge)
 * @param angle    for an edge marker, the direction to the point on the screen in radians
 *                 (0 is right, π/2 is down)
 */
public record ScreenPlacement(double x, double y, boolean onScreen, double angle) {
    private static final String[] ARROWS = {"→", "↘", "↓", "↙", "←", "↖", "↑", "↗"};

    /**
     * Places a point on a GUI of the given size.
     *
     * @param margin how far from the screen's edge an edge marker stays
     */
    public static ScreenPlacement place(double ndcX, double ndcY, double ndcZ, int width, int height, int margin) {
        boolean behind = ndcZ > 1 || ndcZ < -1;
        if (!behind && Math.abs(ndcX) <= 1 && Math.abs(ndcY) <= 1) {
            return new ScreenPlacement((ndcX + 1) / 2 * width, (1 - ndcY) / 2 * height, true, 0);
        }
        // Behind the camera the projection mirrors the point
        double dx = behind ? -ndcX : ndcX;
        double dy = behind ? ndcY : -ndcY;
        if (dx == 0 && dy == 0) {
            dy = 1;
        }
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

    /** How far the marker is from the screen's centre, in GUI pixels. */
    public double distanceFromCentre(int width, int height) {
        return Math.hypot(x - width / 2.0, y - height / 2.0);
    }
}
