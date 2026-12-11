package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

class GallerySelectionTest {
    private static final List<String> TILES = List.of("a", "b", "c", "d", "e");

    @TempDir
    Path folder;

    private static GallerySelection shown() {
        GallerySelection selection = new GallerySelection();
        selection.show(TILES, false);
        return selection;
    }

    @Test
    void aClickSelectsOneAndCtrlClickAddsOrRemovesOne() {
        GallerySelection selection = shown();

        selection.click("b");
        assertEquals(Set.of("b"), selection.selected());
        assertEquals("b", selection.single());
        selection.toggle("d");
        selection.toggle("e");
        assertEquals(Set.of("b", "d", "e"), selection.selected());
        assertNull(selection.single());
        selection.toggle("d");
        assertEquals(Set.of("b", "e"), selection.selected());
        selection.click("c");
        assertEquals(Set.of("c"), selection.selected());
        selection.toggle("unknown");
        selection.click("unknown");
        assertEquals(0, selection.size());
    }

    @Test
    void shiftClickSelectsTheRangeFromTheLastClickedTileInTheFiltersOrder() {
        GallerySelection selection = shown();

        // Nothing clicked yet: it selects that one
        selection.range("c");
        assertEquals(Set.of("c"), selection.selected());
        selection.range("e");
        assertEquals(Set.of("c", "d", "e"), selection.selected());
        // Backwards, from the same anchor
        selection.range("a");
        assertEquals(Set.of("a", "b", "c"), selection.selected());
        selection.toggle("e");
        selection.range("d");
        assertEquals(Set.of("d", "e"), selection.selected());
        assertTrue(selection.contains("e"));
    }

    @Test
    void itHoldsOnlyTilesTheFilterShowsAndAnotherFilterClearsIt() {
        GallerySelection selection = shown();
        selection.click("a");
        selection.toggle("c");
        selection.toggle("e");

        // The same filter, a tile gone (forgotten, or sent under For sale)
        selection.show(List.of("a", "b", "c", "d"), false);
        assertEquals(Set.of("a", "c"), selection.selected());
        selection.show(List.of("b", "c", "d"), false);
        selection.range("d");
        assertEquals(Set.of("c", "d"), selection.selected());

        selection.show(List.of("c", "d"), true);
        assertEquals(0, selection.size());
        selection.range("d");
        assertEquals(Set.of("d"), selection.selected());
        selection.clear();
        assertEquals(0, selection.size());
    }

    @Test
    void theButtonsCountWhatCanBeAdded() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);
        List<String> hashes = new ArrayList<>();
        for (int seed = 1; seed <= 4; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (4 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed, "", seen), colors, 0);
            hashes.add(hash);
        }
        cache.sent(hashes.get(1), null, true, 0);
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(2), 0), new Piece.Cell(hashes.get(3), 0)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);
        List<String> ids = List.of(hashes.get(0), hashes.get(1), GallerySelection.PIECE + wall.key(), "0".repeat(64));

        assertEquals(2, GallerySelection.addable(ids, cache));
        assertEquals(List.of(wall.key()), GallerySelection.pieces(ids));
        assertEquals(3, GallerySelection.pictures(ids).size());
        assertEquals("Add 12 to PVC Trades", GallerySelection.addLabel(12));
        assertEquals("Forget 12", GallerySelection.forgetLabel(12));
        assertEquals("Add all 40", GallerySelection.addAllLabel(40, false));
        assertEquals("Add all 40? Click again", GallerySelection.addAllLabel(40, true));
        cache.pieceSent(wall.key(), cache.piece(wall.key()).seen(), false, 0);
        assertEquals(1, GallerySelection.addable(ids, cache));
        assertFalse(GallerySelection.addable(List.of(), cache) > 0);
    }
}
