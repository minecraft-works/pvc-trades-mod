package com.minecraftworks.pvctrades.route;

import org.jspecify.annotations.Nullable;

/**
 * A place in one of the worlds {@code overworld}, {@code the_nether} or {@code the_end}.
 */
public record Position(double x, double y, double z, String world) {
    public static final String OVERWORLD = "overworld";
    public static final String NETHER = "the_nether";
    public static final String END = "the_end";

    private static final double NETHER_SCALE = 8;

    /** This place in overworld blocks: a Nether position × 8. */
    public Position toOverworld() {
        return NETHER.equals(world) ? new Position(x * NETHER_SCALE, y, z * NETHER_SCALE, OVERWORLD) : this;
    }

    /**
     * This place as seen from another world: the same in the same world, scaled
     * between the overworld and the Nether, and {@code null} to or from the End.
     */
    public @Nullable Position in(String target) {
        if (world.equals(target)) {
            return this;
        }
        if (END.equals(world) || END.equals(target)) {
            return null;
        }
        Position overworld = toOverworld();
        return NETHER.equals(target)
                ? new Position(overworld.x / NETHER_SCALE, y, overworld.z / NETHER_SCALE, NETHER)
                : overworld;
    }

    /** Horizontal distance in overworld blocks, across the overworld and the Nether. */
    public double distanceTo(Position other) {
        Position a = toOverworld();
        Position b = other.toOverworld();
        return Math.hypot(a.x - b.x, a.z - b.z);
    }
}
