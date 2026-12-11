package com.minecraftworks.pvctrades.mapart;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * A map's picture as it hangs, turned in its frame, and how well two maps hanging side by side continue each other
 * across their seam. The turn is the one the game draws (and the gallery's textures): a quarter clockwise per step.
 */
public final class MapEdges {
    /** Pixels across and down. */
    public static final int SIDE = 128;
    /** Two colours this close (RGB distance) are the same colour, as dithering and shades go. */
    static final int NEAR_RGB = 32;
    /** An edge where one colour covers this share is plain: it tells nothing about its neighbour. */
    static final double PLAIN_SHARE = 0.9;

    private static final int LAST = SIDE - 1;
    private static final int QUARTER_TURNS = 4;
    private static final int CHANNEL = 0xFF;

    private MapEdges() {}

    /**
     * How a seam looks.
     *
     * @param continuity the share of the 128 pixel pairs across it that are near in colour, 0–1
     * @param informative false when on both sides one colour covers {@link #PLAIN_SHARE} of the edge
     */
    public record Seam(double continuity, boolean informative) {}

    /**
     * The index of the stored pixel shown at a place of the map as it hangs.
     *
     * @param x across, as shown
     * @param y down, as shown
     * @param rotation quarter turns clockwise
     * @return {@code y × 128 + x} of the stored indices
     */
    public static int source(int x, int y, int rotation) {
        return switch (Math.floorMod(rotation, QUARTER_TURNS)) {
            case 1 -> (LAST - x) * SIDE + y;
            case 2 -> (LAST - y) * SIDE + (LAST - x);
            case 3 -> x * SIDE + (LAST - y);
            default -> y * SIDE + x;
        };
    }

    /**
     * How well two neighbours continue each other.
     *
     * @param first the left (or upper) map's indices
     * @param second the right (or lower) map's indices
     * @param across side by side (first's right column against second's left column), else one over the other
     * @param rgb a colour index's colour, {@code 0xRRGGBB}
     */
    public static Seam seam(
            byte[] first, int firstRotation, byte[] second, int secondRotation, boolean across, IntUnaryOperator rgb) {
        int[] a = new int[SIDE];
        int[] b = new int[SIDE];
        for (int i = 0; i < SIDE; i++) {
            int firstAt = across ? source(LAST, i, firstRotation) : source(i, LAST, firstRotation);
            int secondAt = across ? source(0, i, secondRotation) : source(i, 0, secondRotation);
            a[i] = Byte.toUnsignedInt(first[firstAt]);
            b[i] = Byte.toUnsignedInt(second[secondAt]);
        }
        int near = 0;
        for (int i = 0; i < SIDE; i++) {
            if (a[i] == b[i] || isNear(rgb.applyAsInt(a[i]), rgb.applyAsInt(b[i]))) {
                near++;
            }
        }
        return new Seam((double) near / SIDE, !(isPlain(a) && isPlain(b)));
    }

    static boolean isNear(int first, int second) {
        int red = (first >> 16 & CHANNEL) - (second >> 16 & CHANNEL);
        int green = (first >> 8 & CHANNEL) - (second >> 8 & CHANNEL);
        int blue = (first & CHANNEL) - (second & CHANNEL);
        return red * red + green * green + blue * blue <= NEAR_RGB * NEAR_RGB;
    }

    private static boolean isPlain(int[] edge) {
        Map<Integer, Integer> counts = new HashMap<>();
        int most = 0;
        for (int index : edge) {
            most = Math.max(most, counts.merge(index, 1, Integer::sum));
        }
        return most >= PLAIN_SHARE * edge.length;
    }
}
