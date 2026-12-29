package com.minecraftworks.pvctrades.bookmark;

/**
 * Pure horizontal layout math for the top-of-screen horizon bar used by far bookmarks (beyond
 * {@link Bookmark#NEAR_DISTANCE} blocks) and off-screen near bookmarks, keeping distant places out of the central field
 * of view.
 */
public final class BookmarkBar {
    /** Fraction of the GUI width spanned by the centered top bar. */
    private static final double BAR_WIDTH_FRACTION = 0.56;
    /** Bearing range mapped from left edge (-90°) to right edge (+90°). */
    private static final double HALF_SPAN_DEGREES = 90.0;

    private BookmarkBar() {}

    /**
     * Relative bearing in degrees {@code (-180, 180]} from the player's look direction to a target block centre.
     * Negative is to the left; positive is to the right.
     */
    public static double relativeYaw(double playerX, double playerZ, double playerYaw, double targetX, double targetZ) {
        double dx = targetX - playerX;
        double dz = targetZ - playerZ;
        // Minecraft yaw: 0 = +Z (south), 90 = -X (west), -90 = +X (east), 180 = -Z (north)
        double targetYaw = Math.toDegrees(Math.atan2(-dx, dz));
        return wrapDegrees(targetYaw - playerYaw);
    }

    /**
     * GUI x coordinate along the centered top bar for a relative bearing in degrees. Bearings beyond ±90° clamp to the
     * left or right end of the bar.
     */
    public static int barX(double deltaYaw, int guiWidth) {
        double clamped = Math.clamp(deltaYaw, -HALF_SPAN_DEGREES, HALF_SPAN_DEGREES);
        double halfBar = guiWidth * BAR_WIDTH_FRACTION / 2.0;
        return (int) Math.round(guiWidth / 2.0 + (clamped / HALF_SPAN_DEGREES) * halfBar);
    }

    /** Wraps an angle in degrees into {@code (-180, 180]}. */
    static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360.0;
        if (wrapped > 180.0) {
            wrapped -= 360.0;
        } else if (wrapped <= -180.0) {
            wrapped += 360.0;
        }
        return wrapped;
    }
}
