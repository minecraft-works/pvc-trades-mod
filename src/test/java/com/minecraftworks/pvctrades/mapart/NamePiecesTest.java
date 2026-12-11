package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

class NamePiecesTest {
    private static final int SIDE = MapEdges.SIDE;

    @TempDir
    Path folder;

    private final Map<String, byte[]> colors = new HashMap<>();
    /** Colours far apart for every index used here: only the same index is near. */
    private final PieceDetector seams = new PieceDetector(
            index -> (index % 4 * 80) << 16 | (index / 4 % 4 * 80) << 8 | (index / 16 % 4 * 80), colors::get);

    private MapArtCache cache;
    private int nextId = 1;

    /** One picture over several maps: slanted stripes, unlike themselves turned over the diagonal. */
    private static byte[] cut(int column, int row) {
        byte[] picture = new byte[MapColors.SIZE];
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                picture[y * SIDE + x] = (byte) (4 + (column * SIDE + x + 3 * (row * SIDE + y)) / 16 % 50);
            }
        }
        return picture;
    }

    /** A picture of one colour, different for each seed. */
    private static byte[] plain(int seed) {
        byte[] picture = new byte[MapColors.SIZE];
        Arrays.fill(picture, (byte) (4 + seed));
        return picture;
    }

    /** Collects a picture carried in the inventory, with a name; its hash. */
    private String collect(String name, byte[] picture) {
        if (cache == null) {
            cache = new MapArtCache(folder, Runnable::run);
        }
        String hash = MapColors.hash(picture);
        colors.put(hash, picture);
        Picture.Seen seen = new Picture.Seen(Picture.Kind.INVENTORY, 10, 64, 20, Position.OVERWORLD);
        cache.see(new MapArtCache.Sighting(hash, nextId++, name, seen), picture, 0);
        return hash;
    }

    private List<NamePieces.Found> find() {
        return NamePieces.find(cache.pictures(), seams);
    }

    private static List<Piece.@Nullable Cell> cells(@Nullable String... hashes) {
        List<Piece.@Nullable Cell> cells = new ArrayList<>();
        for (String hash : hashes) {
            cells.add(hash == null ? null : new Piece.Cell(hash, 0));
        }
        return cells;
    }

    @Test
    void readsWhereANameSaysItsMapGoes() {
        assertEquals(new NameHints.Hint("Napoleon", NameHints.Scheme.NUMBERS, 1, 0), NameHints.of("Napoleon 1_0"));
        assertEquals(new NameHints.Hint("Napoleon", NameHints.Scheme.NUMBERS, 1, 0), NameHints.of("Napoleon_1-0"));
        assertEquals(new NameHints.Hint("Map", NameHints.Scheme.NUMBERS, 1, 2), NameHints.of("Map (1,2)"));
        assertEquals(new NameHints.Hint("Map", NameHints.Scheme.NUMBERS, 1, 2), NameHints.of("Map 1,2"));
        assertEquals(new NameHints.Hint("BIF Logo", NameHints.Scheme.GRID, 2, 0), NameHints.of(" BIF Logo TR "));
        assertEquals(new NameHints.Hint("Castle", NameHints.Scheme.GRID, 0, 0), NameHints.of("Castle top left"));
        assertEquals(new NameHints.Hint("Castle", NameHints.Scheme.GRID, 1, 2), NameHints.of("Castle bottom"));
        assertEquals(new NameHints.Hint("Mosaic", NameHints.Scheme.GRID, 1, 1), NameHints.of("Mosaic C"));
        assertEquals(new NameHints.Hint("Mosaic", NameHints.Scheme.GRID, 1, 1), NameHints.of("Mosaic mm"));
        assertEquals(new NameHints.Hint("Mural", NameHints.Scheme.ROW_COLUMN, 3, 2), NameHints.of("Mural r2c3"));
        assertEquals(new NameHints.Hint("Mural", NameHints.Scheme.ROW_COLUMN, 2, 1), NameHints.of("Mural row 1 col 2"));
        assertNull(NameHints.of("Sunset"));
        assertNull(NameHints.of("Story 1/4"));
        assertNull(NameHints.of("Part 2 of 4"));
        assertNull(NameHints.of("C"));
        assertNull(NameHints.of("Bottle"));
        assertEquals("napoleon\nNUMBERS", NameHints.of("NAPOLEON 0_0").group());
    }

    @Test
    void napoleonsNumbersAreColumnThenRow() {
        String topLeft = collect("Napoleon 0_0", cut(0, 0));
        String bottomLeft = collect("Napoleon 0_1", cut(0, 1));
        String topRight = collect("Napoleon 1_0", cut(1, 0));
        String bottomRight = collect("Napoleon 1_1", cut(1, 1));

        List<NamePieces.Found> found = find();

        assertEquals(1, found.size());
        assertEquals(
                new Piece.Layout(2, 2, cells(topLeft, topRight, bottomLeft, bottomRight)),
                found.getFirst().layout());
        assertEquals("Napoleon", found.getFirst().name());
        assertEquals(topLeft, found.getFirst().topLeft());
    }

    @Test
    void numbersAreReadRowThenColumnWhenThePicturesFitBetterSo() {
        // Named row_col: "Tower 0_1" is the top right
        String topLeft = collect("Tower 0_0", cut(0, 0));
        String topRight = collect("Tower 0_1", cut(1, 0));
        String bottomLeft = collect("Tower 1_0", cut(0, 1));
        String bottomRight = collect("Tower 1_1", cut(1, 1));

        assertEquals(
                new Piece.Layout(2, 2, cells(topLeft, topRight, bottomLeft, bottomRight)),
                find().getFirst().layout());
    }

    @Test
    void cornersMakeTwoByTwoOrThreeByThreeAndMissingMapsAreEmpty() {
        String tl = collect("BIF Logo TL", plain(1));
        String tr = collect("BIF Logo TR", plain(2));
        String bl = collect("bif logo BL", plain(3));
        List<String> mosaic = new ArrayList<>();
        int seed = 10;
        for (String row : List.of("T", "M", "B")) {
            for (String column : List.of("L", "C", "R")) {
                mosaic.add(collect("Mosaic " + row + column, plain(seed++)));
            }
        }
        collect("Sunset", plain(30));
        collect("Sunset", plain(31));

        List<NamePieces.Found> found = find();

        assertEquals(2, found.size());
        assertEquals(
                new Piece.Layout(2, 2, cells(tl, tr, bl, null)), found.get(0).layout());
        assertEquals(
                new Piece.Layout(3, 3, cells(mosaic.toArray(String[]::new))),
                found.get(1).layout());
    }

    @Test
    void twoPicturesNamingOnePlaceMakeNothing() {
        collect("Duo TL", plain(1));
        collect("Duo TL", plain(2));
        collect("Duo TR", plain(3));
        collect("Solo 0_0", plain(4));

        assertTrue(find().isEmpty());
    }

    @Test
    void theCacheKeepsNamePiecesUnlessAWallHasTheirMaps() {
        String topLeft = collect("Napoleon 0_0", cut(0, 0));
        String bottomLeft = collect("Napoleon 0_1", cut(0, 1));
        String topRight = collect("Napoleon 1_0", cut(1, 0));
        String bottomRight = collect("Napoleon 1_1", cut(1, 1));
        NamePieces.Found byNames = find().getFirst();

        assertTrue(cache.seeNamePiece(byNames, 0));
        assertFalse(cache.seeNamePiece(byNames, 0));
        Piece kept = cache.piece(byNames.layout().key());
        assertEquals(Piece.Source.NAME, kept.source());
        assertEquals(Picture.Kind.INVENTORY, kept.seen().kind());
        cache.save();
        assertEquals(
                Piece.Source.NAME,
                new MapArtCache(folder, Runnable::run).piece(kept.key()).source());

        // The same maps found on a wall, turned another way: the wall wins
        Piece.Layout wall = new Piece.Layout(
                2,
                2,
                List.of(
                        new Piece.Cell(topLeft, 0),
                        new Piece.Cell(topRight, 0),
                        new Piece.Cell(bottomLeft, 0),
                        new Piece.Cell(bottomRight, 1)));
        assertTrue(cache.seePiece(new PieceDetector.Found(wall, "Napoleon", -45, 67, 54), Position.OVERWORLD, 1_000));
        assertNull(cache.piece(kept.key()));
        assertFalse(cache.seeNamePiece(byNames, 2_000));
    }
}
