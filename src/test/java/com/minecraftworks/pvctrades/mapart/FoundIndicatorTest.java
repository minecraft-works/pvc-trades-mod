package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class FoundIndicatorTest {
    private static final long SHOW = FoundIndicator.SHOW_MS;

    private final FoundIndicator found = new FoundIndicator();

    private static Map<String, Piece.Layout> wall(String key, int width, int height, String... hashes) {
        List<Piece.Cell> cells =
                Arrays.stream(hashes).map(hash -> new Piece.Cell(hash, 0)).toList();
        Map<String, Piece.Layout> pieces = new LinkedHashMap<>();
        pieces.put(key, new Piece.Layout(width, height, new ArrayList<>(cells)));
        return pieces;
    }

    @Test
    void addsUpWhileFindsKeepComingThenStartsAfresh() {
        assertFalse(found.found(List.of(), Map.of(), 0));
        assertNull(found.text(0));

        assertTrue(found.found(List.of("a", "b", "c"), Map.of(), 1_000));
        assertEquals("Map art: +3 found", found.text(1_000));
        // More within the window: they add up, and the window starts again from the last find
        found.found(List.of("c", "d", "e", "f", "g"), Map.of(), 1_000 + SHOW - 1);
        assertEquals("Map art: +7 found", found.text(1_000 + SHOW - 1));
        assertTrue(found.isShown(1_000 + 2 * SHOW - 2));
        assertFalse(found.isShown(1_000 + 2 * SHOW - 1));
        assertNull(found.text(1_000 + 2 * SHOW));

        // Later: a new count
        found.found(List.of("h"), Map.of(), 100_000);
        assertEquals("Map art: +1 found", found.text(100_000));
    }

    @Test
    void aLargerPictureCountsOnceWithItsSize() {
        found.found(List.of("a", "b", "c", "d"), Map.of(), 0);
        found.found(List.of(), wall("k", 2, 2, "a", "b", "c", "d"), 1_000);

        assertEquals("Map art: +1 found (2×2)", found.text(1_000));

        found.found(List.of("x"), wall("k2", 2, 1, "y", "z"), 2_000);
        assertEquals(3, found.count());
        assertEquals("Map art: +3 found (2×2, 2×1)", found.text(2_000));
        found.found(List.of(), wall("k3", 1, 2, "p", "q"), 2_500);
        assertEquals("Map art: +4 found (3 larger)", found.text(2_500));
    }

    @Test
    void fadesOutAtItsEnd() {
        found.found(List.of("a"), Map.of(), 0);

        assertEquals(1f, found.opacity(SHOW - FoundIndicator.FADE_MS));
        assertEquals(0.5f, found.opacity(SHOW - FoundIndicator.FADE_MS / 2));
        assertEquals(0f, found.opacity(SHOW));
    }
}
