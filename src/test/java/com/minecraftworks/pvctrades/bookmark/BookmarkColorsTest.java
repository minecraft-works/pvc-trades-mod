package com.minecraftworks.pvctrades.bookmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;

class BookmarkColorsTest {
    @Test
    void normalizesHexColors() {
        assertEquals("#38f2a8", BookmarkColors.normalize(" #38F2A8 "));
        assertNull(BookmarkColors.normalize("#fff"));
        assertNull(BookmarkColors.normalize("#zzzzzz"));
        assertNull(BookmarkColors.normalize("38f2a8"));
    }

    @Test
    void convertsHslToHex() {
        assertEquals("#ff0000", BookmarkColors.hslToHex(0, 1, 0.5));
        assertEquals("#00ff00", BookmarkColors.hslToHex(120, 1, 0.5));
        assertEquals("#0000ff", BookmarkColors.hslToHex(240, 1, 0.5));
    }

    @Test
    void mapsCoordinatesGeometricallyAndAlignsNetherWithOverworld() {
        String east = BookmarkColors.forCoords(800, 0, Position.OVERWORLD);
        String netherEast = BookmarkColors.forCoords(100, 0, Position.NETHER);
        String west = BookmarkColors.forCoords(-800, 0, Position.OVERWORLD);
        assertNotNull(BookmarkColors.normalize(east));
        assertEquals(east, netherEast);
        assertNotEquals(east, west);
    }

    @Test
    void generatesOpaqueIds() {
        String id = BookmarkColors.createId(() -> 0.0);
        assertEquals("bm_000000000000", id);
        assertTrue(id.matches("^bm_[0-9a-z]{12}$"));
    }
}
