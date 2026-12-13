package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

class MapHashesTest {
    private static byte[] picture(int color) {
        byte[] colors = new byte[MapColors.SIZE];
        Arrays.fill(colors, (byte) color);
        return colors;
    }

    @Test
    void aLockedMapIsHashedOnceASession() {
        MapHashes hashes = new MapHashes();
        byte[] colors = picture(10);
        String hash = MapColors.hash(colors);

        assertEquals(hash, hashes.hash(7, true, colors));
        // A locked map never changes: what the client holds for its id is the same picture
        assertEquals(hash, hashes.hash(7, true, picture(11)));
        hashes.clear();
        assertEquals(MapColors.hash(picture(11)), hashes.hash(7, true, picture(11)));
    }

    @Test
    void anUnlockedMapIsHashedAgainWhenItsColoursChange() {
        MapHashes hashes = new MapHashes();

        assertEquals(MapColors.hash(picture(10)), hashes.hash(7, false, picture(10)));
        assertEquals(MapColors.hash(picture(10)), hashes.hash(7, false, picture(10)));
        assertEquals(MapColors.hash(picture(12)), hashes.hash(7, false, picture(12)));
    }

    @Test
    void anEmptyMapHasNoHash() {
        MapHashes hashes = new MapHashes();

        assertNull(hashes.hash(1, true, picture(0)));
        assertNull(hashes.hash(2, false, picture(0)));
        assertNull(hashes.hash(2, false, picture(0)));
        assertNull(hashes.hash(3, true, new byte[4]));
    }
}
