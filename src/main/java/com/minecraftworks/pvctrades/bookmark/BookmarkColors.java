package com.minecraftworks.pvctrades.bookmark;

import java.util.Locale;
import java.util.function.DoubleSupplier;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * Generates opaque bookmark ids and deterministic, vivid, emissive {@code #rrggbb} colours derived geometrically from
 * world coordinates so nearby places share closely related colours and linked Nether/Overworld portals share the same
 * colour.
 */
public final class BookmarkColors {
    private static final String ID_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz";
    private static final int ID_LENGTH = 12;
    private static final double NETHER_SCALE = 8.0;
    private static final double DISTANCE_FALLOFF = 3000.0;

    private BookmarkColors() {}

    /** Normalizes a {@code #rrggbb} hex colour to lowercase, or returns {@code null} when invalid. */
    public static @Nullable String normalize(String color) {
        String lower = color.trim().toLowerCase(Locale.ROOT);
        if (lower.length() != 7 || lower.charAt(0) != '#') {
            return null;
        }
        for (int i = 1; i < 7; i++) {
            char c = lower.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) {
                return null;
            }
        }
        return lower;
    }

    /** Generates an opaque bookmark id ({@code bm_<12 chars>}). */
    public static String createId(DoubleSupplier random) {
        StringBuilder sb = new StringBuilder(3 + ID_LENGTH);
        sb.append("bm_");
        for (int i = 0; i < ID_LENGTH; i++) {
            int index = Math.clamp(
                    (int) Math.floor(random.getAsDouble() * ID_ALPHABET.length()), 0, ID_ALPHABET.length() - 1);
            sb.append(ID_ALPHABET.charAt(index));
        }
        return sb.toString();
    }

    /**
     * Computes a deterministic, vivid, emissive {@code #rrggbb} colour from world coordinates:
     * <ul>
     *   <li>Hue follows the compass angle around {@code (0, 0)} (Nether scaled ×8).</li>
     *   <li>Saturation stays high ({@code 0.92}) and lightness shifts smoothly with distance from spawn
     *       ({@code 0.68} near spawn to {@code 0.56} far out).</li>
     * </ul>
     */
    public static String forCoords(int x, int z, String world) {
        double scale = Position.NETHER.equals(world) ? NETHER_SCALE : 1.0;
        double ox = x * scale;
        double oz = z * scale;
        double angle = Math.toDegrees(Math.atan2(oz, ox));
        double hue = (angle + 360.0) % 360.0;
        double distance = Math.hypot(ox, oz);
        double lightness = 0.68 - 0.12 * (1.0 - Math.exp(-distance / DISTANCE_FALLOFF));
        return hslToHex(hue, 0.92, lightness);
    }

    /** Converts HSL (h in degrees, s and l in {@code [0, 1]}) to lowercase {@code #rrggbb}. */
    static String hslToHex(double hue, double saturation, double lightness) {
        double h = ((hue % 360.0) + 360.0) % 360.0;
        double chroma = (1.0 - Math.abs(2.0 * lightness - 1.0)) * saturation;
        double secondary = chroma * (1.0 - Math.abs(((h / 60.0) % 2.0) - 1.0));
        double match = lightness - chroma / 2.0;
        int sector = (int) Math.floor(h / 60.0);
        double r;
        double g;
        double b;
        switch (sector) {
            case 0 -> {
                r = chroma;
                g = secondary;
                b = 0;
            }
            case 1 -> {
                r = secondary;
                g = chroma;
                b = 0;
            }
            case 2 -> {
                r = 0;
                g = chroma;
                b = secondary;
            }
            case 3 -> {
                r = 0;
                g = secondary;
                b = chroma;
            }
            case 4 -> {
                r = secondary;
                g = 0;
                b = chroma;
            }
            default -> {
                r = chroma;
                g = 0;
                b = secondary;
            }
        }
        return String.format(
                Locale.ROOT,
                "#%02x%02x%02x",
                Math.clamp(Math.round((r + match) * 255.0), 0, 255),
                Math.clamp(Math.round((g + match) * 255.0), 0, 255),
                Math.clamp(Math.round((b + match) * 255.0), 0, 255));
    }
}
