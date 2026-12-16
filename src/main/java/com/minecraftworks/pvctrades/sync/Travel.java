package com.minecraftworks.pvctrades.sync;

import java.util.Locale;

/**
 * How the player moves, the {@code travel} of a {@code presence} (docs/sync-protocol.md): in the order of the web's
 * {@code PRESENCE_TRAVEL_MODES}. {@link #RIDE} is any mount without a mode of its own (pig, strider, …).
 */
public enum Travel {
    WALK,
    SWIM,
    ELYTRA,
    BOAT,
    MINECART,
    HORSE,
    RIDE;

    /** The protocol's name: {@code walk}, {@code elytra}, … */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
