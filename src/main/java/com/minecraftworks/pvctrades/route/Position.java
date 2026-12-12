package com.minecraftworks.pvctrades.route;

import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * A place in one of the worlds {@code overworld}, {@code the_nether} or {@code the_end}: any other name is read as one
 * of them ({@link #worldId}).
 */
public record Position(double x, double y, double z, String world) {
    public static final String OVERWORLD = "overworld";
    public static final String NETHER = "the_nether";
    public static final String END = "the_end";

    private static final double NETHER_SCALE = 8;

    public Position {
        world = worldId(world);
    }

    /**
     * The protocol's id of a world name, as the website's {@code getWorldId} ({@code src/map/worlds.ts}) reads it:
     * a name containing "nether" is {@link #NETHER}, else one containing "end" {@link #END}, else {@link #OVERWORLD}.
     * Synced data may hold the shop feed's names ("World", "World_nether"), which older websites wrote into the cart.
     */
    public static String worldId(String world) {
        String lower = world.toLowerCase(Locale.ROOT);
        if (lower.contains("nether")) {
            return NETHER;
        }
        return lower.contains("end") ? END : OVERWORLD;
    }

    /** This place in overworld blocks: a Nether position × 8. */
    public Position toOverworld() {
        return NETHER.equals(world) ? new Position(x * NETHER_SCALE, y, z * NETHER_SCALE, OVERWORLD) : this;
    }

    /**
     * This place as seen from another world: the same in the same world, scaled
     * between the overworld and the Nether, and {@code null} to or from the End.
     */
    public @Nullable Position in(String targetWorld) {
        String target = worldId(targetWorld);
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
