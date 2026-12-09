package com.minecraftworks.pvctrades.marker;

import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * Where a box goes on the screen (the route panel, the fixed deals box): how far across and down, in percent of the room
 * the screen leaves around it. 0 puts it against the left or top edge, 100 against the right
 * or bottom edge, 50 in the middle; every place in between works too.
 *
 * @param x across, 0 (left) to 100 (right)
 * @param y down, 0 (top) to 100 (bottom)
 */
public record PanelPosition(int x, int y) {
    public static final int MAX = 100;
    /** Left, a third down: below a minimap in the top left corner. */
    public static final PanelPosition DEFAULT = new PanelPosition(0, 33);

    public PanelPosition {
        x = within(x);
        y = within(y);
    }

    /**
     * The position a config of version 0.3.0 named.
     *
     * @param name {@code LEFT}, {@code TOP_LEFT}, {@code TOP_RIGHT} or {@code RIGHT}
     * @return the position, or {@code null} for another name
     */
    public static @Nullable PanelPosition named(String name) {
        return switch (name.toUpperCase(Locale.ROOT)) {
            case "LEFT" -> DEFAULT;
            case "TOP_LEFT" -> new PanelPosition(0, 0);
            case "TOP_RIGHT" -> new PanelPosition(MAX, 0);
            case "RIGHT" -> new PanelPosition(MAX, DEFAULT.y);
            default -> null;
        };
    }

    /**
     * The panel's top left corner, keeping the panel at least {@code margin} from the edges
     * (the top and left edges when it does not fit).
     *
     * @param width  the panel's width on the screen
     * @param height the panel's height on the screen
     * @return {x, y} in GUI pixels
     */
    public int[] place(int screenWidth, int screenHeight, int width, int height, int margin) {
        return new int[] {offset(screenWidth, width, margin, x), offset(screenHeight, height, margin, y)};
    }

    private static int offset(int screen, int size, int margin, int percent) {
        int room = Math.max(0, screen - 2 * margin - size);
        return margin + Math.round(room * percent / (float) MAX);
    }

    private static int within(int percent) {
        return Math.clamp(percent, 0, MAX);
    }
}
