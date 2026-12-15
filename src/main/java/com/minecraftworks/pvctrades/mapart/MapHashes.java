package com.minecraftworks.pvctrades.mapart;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * The pictures' hashes of the maps the game shows, by map id, so a map in view isn't hashed every look: a locked map's
 * once a session (it never changes), an unlocked map's again whenever its colours change (a cheap checksum tells).
 * Used on one thread.
 */
public final class MapHashes {
    /** This session's hashes of locked maps by map id. */
    private final Map<Integer, String> locked = new HashMap<>();
    /** Unlocked maps' last hashes, kept only with the checksum of the colours they were worked out from. */
    private final Map<Integer, Checked> unlocked = new HashMap<>();

    /** An unlocked map's colours' checksum and their hash ({@code null}: no picture). */
    private record Checked(int checksum, @Nullable String hash) {}

    /**
     * A map's picture's {@link MapColors#hash}, {@code null} when its colours are no picture ({@link
     * MapColors#isPicture}).
     *
     * @param isLocked whether the map is locked: then its first hash stays for the session
     */
    public @Nullable String hash(int mapId, boolean isLocked, byte[] colors) {
        return isLocked ? lockedHash(mapId, colors) : unlockedHash(mapId, colors);
    }

    private @Nullable String lockedHash(int id, byte[] colors) {
        String hash = locked.get(id);
        if (hash == null && MapColors.isPicture(colors)) {
            hash = MapColors.hash(colors);
            locked.put(id, hash);
        }
        return hash;
    }

    private @Nullable String unlockedHash(int id, byte[] colors) {
        int checksum = Arrays.hashCode(colors);
        Checked known = unlocked.get(id);
        if (known != null && known.checksum() == checksum) {
            return known.hash();
        }
        String hash = MapColors.isPicture(colors) ? MapColors.hash(colors) : null;
        unlocked.put(id, new Checked(checksum, hash));
        return hash;
    }

    /** Forgets every hash: another server's map ids are other maps. */
    public void clear() {
        locked.clear();
        unlocked.clear();
    }
}
