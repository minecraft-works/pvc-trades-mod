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
    /**
     * A seam continues strongly when the colours change across it at most this much more than they change from
     * each edge to the line beside it inside its own map ({@link Seam#ratio}).
     */
    static final double STRONG_RATIO = 1.5;
    /** A strong seam has at least this many pixels on its edges that are not their edge's background colour. */
    static final int MIN_FEATURES = 8;
    /** ... and at least this share of them continue across it (shapes go on, not only the background). */
    static final double MIN_FEATURE_SHARE = 0.1;
    /** A seam is clearly broken when the colours change across it this much more than inside the maps. */
    static final double BROKEN_RATIO = 3.0;
    /** ... or when less than this share of its pixel pairs match and its shapes don't go on. */
    static final double BROKEN_SHARE = 0.3;
    /** ... less than this share of its shapes going on. */
    static final double BROKEN_FEATURE_SHARE = 0.05;
    /** Added to the change inside the maps, so a seam between two nearly plain edges isn't judged on noise. */
    private static final double RATIO_FLOOR = 4;

    private static final int LAST = SIDE - 1;
    private static final int QUARTER_TURNS = 4;
    private static final int CHANNEL = 0xFF;

    private MapEdges() {}

    /**
     * How a seam looks.
     *
     * @param continuity the share of the 128 pixel pairs across it that are near in colour, 0–1
     * @param informative false when on both sides one colour covers {@link #PLAIN_SHARE} of the edge
     * @param ratio the mean colour change across the seam over the mean change from each edge to the line beside it
     *     inside its map: about 1 where a picture goes on, far more where two pictures meet
     * @param features the pixel pairs where either edge isn't its edge's most common (background) colour
     * @param featuresNear of those, the pairs near in colour: shapes that go on across the seam
     */
    public record Seam(double continuity, boolean informative, double ratio, int features, int featuresNear) {
        /** Shapes and colours go on across it as they do inside the maps: one picture, whatever the names say. */
        public boolean strong() {
            return informative
                    && features >= MIN_FEATURES
                    && ratio <= STRONG_RATIO
                    && featuresNear >= MIN_FEATURE_SHARE * features;
        }

        /** Clearly two pictures meeting. */
        public boolean broken() {
            return informative
                    && (ratio > BROKEN_RATIO
                            || (continuity < BROKEN_SHARE
                                    && featuresNear < BROKEN_FEATURE_SHARE * Math.max(1, features)));
        }
    }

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
        int[] insideA = new int[SIDE];
        int[] insideB = new int[SIDE];
        for (int i = 0; i < SIDE; i++) {
            a[i] = Byte.toUnsignedInt(first[across ? source(LAST, i, firstRotation) : source(i, LAST, firstRotation)]);
            b[i] = Byte.toUnsignedInt(second[across ? source(0, i, secondRotation) : source(i, 0, secondRotation)]);
            insideA[i] = Byte.toUnsignedInt(
                    first[across ? source(LAST - 1, i, firstRotation) : source(i, LAST - 1, firstRotation)]);
            insideB[i] =
                    Byte.toUnsignedInt(second[across ? source(1, i, secondRotation) : source(i, 1, secondRotation)]);
        }
        int backgroundA = rgb.applyAsInt(commonest(a));
        int backgroundB = rgb.applyAsInt(commonest(b));
        int near = 0;
        int features = 0;
        int featuresNear = 0;
        double change = 0;
        double inside = 0;
        for (int i = 0; i < SIDE; i++) {
            int colourA = rgb.applyAsInt(a[i]);
            int colourB = rgb.applyAsInt(b[i]);
            boolean close = a[i] == b[i] || isNear(colourA, colourB);
            if (close) {
                near++;
            }
            if (!isNear(colourA, backgroundA) || !isNear(colourB, backgroundB)) {
                features++;
                if (close) {
                    featuresNear++;
                }
            }
            change += distance(colourA, colourB);
            inside +=
                    (distance(colourA, rgb.applyAsInt(insideA[i])) + distance(colourB, rgb.applyAsInt(insideB[i]))) / 2;
        }
        return new Seam(
                (double) near / SIDE,
                !(isPlain(a) && isPlain(b)),
                change / (inside + RATIO_FLOOR * SIDE),
                features,
                featuresNear);
    }

    private static double distance(int first, int second) {
        int red = (first >> 16 & CHANNEL) - (second >> 16 & CHANNEL);
        int green = (first >> 8 & CHANNEL) - (second >> 8 & CHANNEL);
        int blue = (first & CHANNEL) - (second & CHANNEL);
        return Math.sqrt(red * red + green * green + blue * blue);
    }

    /** The colour index most of an edge has. */
    private static int commonest(int[] edge) {
        Map<Integer, Integer> counts = new HashMap<>();
        int best = edge[0];
        int most = 0;
        for (int index : edge) {
            int count = counts.merge(index, 1, Integer::sum);
            if (count > most) {
                most = count;
                best = index;
            }
        }
        return best;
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
