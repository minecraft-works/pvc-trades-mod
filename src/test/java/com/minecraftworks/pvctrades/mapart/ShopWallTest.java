package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

/**
 * The walls players got wrong or right on the live site (a shop wall of single fan-art maps hung edge to edge, and
 * larger pictures elsewhere), with made-up pictures standing in for theirs: separate pictures with plain backgrounds
 * stay apart even when one artist made them in a row; pictures that go on across a seam join whatever their names.
 */
class ShopWallTest {
    private static final int SIDE = MapEdges.SIDE;
    private static final int LAST = SIDE - 1;
    private static final int WHITE = 4;
    private static final int NIGHT = 8;

    /** Colours far apart for every index used here (4–63): only the same index is near. */
    private static int rgb(int index) {
        return (index % 4 * 80) << 16 | (index / 4 % 4 * 80) << 8 | (index / 16 % 4 * 80);
    }

    @TempDir
    Path folder;

    private final Map<String, byte[]> pictures = new HashMap<>();
    private final PieceDetector detector = new PieceDetector(ShopWallTest::rgb, pictures::get);

    /** One picture over several maps (stripes of a slope and offset its own), cut at a column and row. */
    private static byte[] cut(int picture, int column, int row) {
        byte[] colors = new byte[MapColors.SIZE];
        int slope = picture % 2 == 0 ? 1 : -1;
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                int bigX = column * SIDE + x;
                int bigY = row * SIDE + y;
                colors[y * SIDE + x] = (byte) (12 + ((bigX + slope * bigY + 4_096) / 16 + picture * 7) % 50);
            }
        }
        return colors;
    }

    /** A picture of its own on a plain background running to its edges: fan art on white, a sign. */
    private static byte[] onPlain(long seed, int background) {
        Random random = new Random(seed);
        byte[] colors = new byte[MapColors.SIZE];
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                boolean drawing = x > 20 && x < LAST - 20 && y > 20 && y < LAST - 20;
                colors[y * SIDE + x] = (byte) (drawing ? 12 + random.nextInt(50) : background);
            }
        }
        return colors;
    }

    /** A night sky: black with a few stars, up to the edges. */
    private static byte[] stars(long seed) {
        Random random = new Random(seed);
        byte[] colors = new byte[MapColors.SIZE];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = (byte) (random.nextInt(100) < 3 ? 12 + random.nextInt(50) : NIGHT);
        }
        return colors;
    }

    private String add(String hash, byte[] colors) {
        pictures.put(hash, colors);
        return hash;
    }

    /** A frame facing south: x grows to the right as seen, y up. */
    private PieceDetector.Frame map(int x, int y, String name, int mapId, byte[] colors) {
        String hash = add(name.isEmpty() ? "#" + mapId : name, colors);
        return new PieceDetector.Frame(x, y, 0, "south", hash, false, 0, name, mapId);
    }

    private static PieceDetector.Frame empty(int x, int y) {
        return new PieceDetector.Frame(x, y, 0, "south", null, false, 0, "", PieceDetector.UNKNOWN_ID);
    }

    /** Each piece found as its maps' hashes, row by row ("-" for an empty frame). */
    private List<List<String>> pieces(PieceDetector.Frame... frames) {
        List<List<String>> found = new ArrayList<>();
        for (PieceDetector.Found piece : detector.find(List.of(frames))) {
            found.add(piece.layout().cells().stream()
                    .map(cell -> cell == null ? "-" : cell.hash())
                    .toList());
        }
        return found;
    }

    @Test
    void separatePicturesOnPlainBackgroundsStayApartThoughMadeInARow() {
        assertEquals(
                List.of(),
                pieces(
                        map(0, 70, "Geto", 30_770, onPlain(1, WHITE)),
                        map(1, 70, "Mahitooo", 30_702, onPlain(2, WHITE))));
        assertEquals(
                List.of(),
                pieces(
                        map(0, 70, "JOIN THE FLOCK", 28_575, onPlain(3, WHITE)),
                        map(1, 70, "Make Tea Not War", 28_493, onPlain(4, WHITE))));
        // A 2 × 2 of night skies: two named, one unnamed made just before one of them
        assertEquals(
                List.of(),
                pieces(
                        map(0, 71, "Another Moon", 29_964, stars(5)),
                        map(1, 71, "Pixle Moon", 27_907, stars(6)),
                        map(0, 70, "", 27_745, stars(7)),
                        empty(1, 70)));
        assertEquals(
                List.of(),
                pieces(map(0, 71, "Yippee", 28_610, cut(1, 0, 0)), map(0, 70, "BakuDeku Slime", 30_466, cut(2, 0, 1))));
    }

    @Test
    void twoTwoMapPicturesAndOneAloneOnOneWall() {
        // "Grian =D" | "Choso and Yuji 1/2" | "Choso and Yuji 2/2" over (empty) | "choso 1/2" | "Choso 2/2"
        assertEquals(
                List.of(List.of("Choso and Yuji 1/2", "Choso and Yuji 2/2"), List.of("choso 1/2", "Choso 2/2")),
                pieces(
                        map(0, 71, "Grian =D", 31_748, onPlain(1, WHITE)),
                        map(1, 71, "Choso and Yuji 1/2", 30_985, onPlain(2, WHITE)),
                        map(2, 71, "Choso and Yuji 2/2", 30_991, onPlain(3, WHITE)),
                        empty(0, 70),
                        map(1, 70, "choso 1/2", 30_879, cut(3, 0, 0)),
                        map(2, 70, "Choso 2/2", 30_916, cut(3, 1, 0))));
        // "Jaskier" + "Priscilla" is one picture; the Witcher logo is its own
        assertEquals(
                List.of(List.of("Jaskier", "Priscilla")),
                pieces(
                        map(0, 70, "Jaskier", 30_063, cut(4, 0, 0)),
                        map(1, 70, "Priscilla", 30_217, cut(4, 1, 0)),
                        map(2, 70, "The Witcher", 30_274, onPlain(5, NIGHT))));
    }

    @Test
    void anUnnamedMapBesideANamedSeriesJoinsOnlyOnAStrongSeam() {
        // TCU Logo 1 | TCU Logo 2 with an unnamed Bill Cipher above the first, made just before it
        assertEquals(
                List.of(List.of("TCU Logo 1", "TCU Logo 2")),
                pieces(
                        map(0, 71, "", 31_460, onPlain(1, WHITE)),
                        map(0, 70, "TCU Logo 1", 31_462, onPlain(2, WHITE)),
                        map(1, 70, "TCU Logo 2", 31_467, onPlain(3, WHITE))));
    }

    @Test
    void picturesThatGoOnAcrossTheSeamJoinWhateverTheirNames() {
        assertEquals(
                List.of(List.of("Rika", "Yuuta")),
                pieces(map(0, 71, "Rika", 30_785, cut(5, 0, 0)), map(0, 70, "Yuuta", 30_787, cut(5, 0, 1))));
        assertEquals(
                List.of(List.of(
                        "Gay Fiery Raccoon 0_0", "Gay Fiery Raccoon 1_0", "Fiery Raccoon 0_1", "Fiery Raccoon 1_1")),
                pieces(
                        map(0, 71, "Gay Fiery Raccoon 0_0", 19_391, cut(6, 0, 0)),
                        map(1, 71, "Gay Fiery Raccoon 1_0", 19_453, cut(6, 1, 0)),
                        map(0, 70, "Fiery Raccoon 0_1", 19_400, cut(6, 0, 1)),
                        map(1, 70, "Fiery Raccoon 1_1", 19_450, cut(6, 1, 1))));
        assertEquals(
                List.of(List.of("mandarini T", "mandrini B")),
                pieces(
                        map(0, 71, "mandarini T", 31_350, cut(7, 0, 0)),
                        map(0, 70, "mandrini B", 31_369, cut(7, 0, 1))));
        assertEquals(
                List.of(List.of("Spawn North West", "Spawn North East", "Spawn South West", "Spawn South East")),
                pieces(
                        map(0, 71, "Spawn North West", 6_499, cut(8, 0, 0)),
                        map(1, 71, "Spawn North East", 6_500, cut(8, 1, 0)),
                        map(0, 70, "Spawn South West", 6_498, cut(8, 0, 1)),
                        map(1, 70, "Spawn South East", 6_501, cut(8, 1, 1))));
        assertEquals(
                List.of(List.of("shiver", "frye")),
                pieces(map(0, 70, "shiver", 26_585, cut(9, 0, 0)), map(1, 70, "frye", 26_520, cut(9, 1, 0))));
        // One series, edges plain: joined by their names
        assertEquals(
                List.of(List.of("Beast (2)", "Beast (1)")),
                pieces(
                        map(0, 70, "Beast (2)", 32_058, onPlain(1, WHITE)),
                        map(1, 70, "Beast (1)", 32_043, onPlain(2, WHITE))));
    }

    @Test
    void mapsNamedOnlyByTheirPlacesAreOneSeries() {
        assertEquals(
                List.of(List.of("Top_left", "Top_right", "Mid_left", "Mid_right", "Bot_left", "Bot_right")),
                pieces(
                        map(0, 68, "Top_left", 29_927, onPlain(1, WHITE)),
                        map(1, 68, "Top_right", 30_412, onPlain(2, WHITE)),
                        map(0, 67, "Mid_left", 30_268, onPlain(3, WHITE)),
                        map(1, 67, "Mid_right", 30_444, onPlain(4, WHITE)),
                        map(0, 66, "Bot_left", 30_363, onPlain(5, WHITE)),
                        map(1, 66, "Bot_right", 30_557, onPlain(6, WHITE))));
    }

    @Test
    void readsPlacesAndSeries() {
        assertEquals(new NameHints.Hint("", NameHints.Scheme.GRID, 0, 0), NameHints.of("Top_left"));
        assertEquals(new NameHints.Hint("", NameHints.Scheme.GRID, 2, 1), NameHints.of("Mid_right"));
        assertEquals(new NameHints.Hint("", NameHints.Scheme.GRID, 0, 2), NameHints.of("Bot-left"));
        assertEquals(new NameHints.Hint("", NameHints.Scheme.GRID, 1, 2), NameHints.of("bottom center"));
        assertEquals(new NameHints.Hint("", NameHints.Scheme.GRID, 2, 2), NameHints.of("BR"));
        assertEquals(
                new NameHints.Hint("MOON GALAXY", NameHints.Scheme.NUMBERS, 0, 1), NameHints.of("0-1 MOON GALAXY"));
        assertEquals(new NameHints.Hint("Name", NameHints.Scheme.NUMBERS, 1, 0), NameHints.of("1_0 Name"));
        assertEquals(new NameHints.Hint("Mural", NameHints.Scheme.NUMBERS, 2, 1), NameHints.of("(2,1) Mural"));
        assertEquals(new NameHints.Hint("Mural", NameHints.Scheme.ROW_COLUMN, 2, 1), NameHints.of("r1c2 Mural"));
        assertEquals("choso and yuji", NameHints.series("Choso and Yuji 2/2"));
        assertEquals("beast", NameHints.series("Beast (2)"));
        assertEquals("tcu logo", NameHints.series("TCU Logo 1"));
        assertEquals("fiery raccoon", NameHints.series("Fiery Raccoon 0_1"));
        assertEquals("2", NameHints.series("2"));
        assertTrue(NameHints.sameSeries("choso 1/2", "Choso 2/2"));
        assertTrue(NameHints.sameSeries("Top_left", "Mid_right"));
        assertTrue(NameHints.sameSeries("", " "));
        assertFalse(NameHints.sameSeries("Geto", "Mahitooo"));
        assertFalse(NameHints.sameSeries("", "TCU Logo 1"));
        assertFalse(NameHints.sameSeries("Gay Fiery Raccoon 0_0", "Fiery Raccoon 0_1"));
    }

    private MapArtCache cache;

    private String collect(String name, int mapId, int x, int y, byte[] colors) {
        String hash = MapColors.hash(colors);
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, x, y, 70, Position.OVERWORLD);
        cache.see(new MapArtCache.Sighting(hash, mapId, name, seen), colors, 0);
        pictures.put(hash, colors);
        return hash;
    }

    private static List<Piece.@Nullable Cell> cells(@Nullable String... hashes) {
        List<Piece.@Nullable Cell> cells = new ArrayList<>();
        for (String hash : hashes) {
            cells.add(hash == null ? null : new Piece.Cell(hash, 0));
        }
        return cells;
    }

    @Test
    void namesOfPlacesAloneMakeAPictureOfTheMapsHangingTogether() {
        cache = new MapArtCache(folder, Runnable::run);
        String topLeft = collect("Top_left", 1, -91, 68, onPlain(1, WHITE));
        String topRight = collect("Top_right", 2, -92, 68, onPlain(2, WHITE));
        String midLeft = collect("Mid_left", 3, -91, 67, onPlain(3, WHITE));
        String midRight = collect("Mid_right", 4, -92, 67, onPlain(4, WHITE));
        String botLeft = collect("Bot_left", 5, -91, 66, onPlain(5, WHITE));
        String botRight = collect("Bot_right", 6, -92, 66, onPlain(6, WHITE));
        // Another picture's corners, far away: not mixed in
        collect("Top_left", 7, 400, 68, onPlain(7, WHITE));
        collect("Top_right", 8, 401, 68, onPlain(8, WHITE));

        List<NamePieces.Found> found = NamePieces.find(cache.pictures(), detector);

        assertEquals(2, found.size());
        NamePieces.Found tall = found.stream()
                .filter(piece -> piece.layout().height() == 3)
                .findFirst()
                .orElseThrow();
        assertEquals(
                new Piece.Layout(2, 3, cells(topLeft, topRight, midLeft, midRight, botLeft, botRight)), tall.layout());
        assertEquals("", tall.name());
        assertTrue(tall.decisive());
    }

    @Test
    void mapsShownLargeByItemDisplaysMakeAPictureByTheirNamesWhereverTheyStand() {
        assertEquals(new NameHints.Hint("RickMap", NameHints.Scheme.GRID, 0, 2), NameHints.of("RickMap: Bottom Left"));
        assertEquals(new NameHints.Hint("RickMap", NameHints.Scheme.GRID, 2, 0), NameHints.of("RickMap:Top Right"));
        assertEquals("rickmap", NameHints.series("RickMap: Top Left"));
        cache = new MapArtCache(folder, Runnable::run);
        // In the art district, each about 3 × 3 blocks large and blocks apart: as display entities, places to visit
        String topLeft = collect("RickMap: Top Left", 41_001, 47, 70, onPlain(1, WHITE));
        String topRight = collect("RickMap: Top Right", 41_002, 51, 70, onPlain(2, WHITE));
        String bottomLeft = collect("RickMap: Bottom Left", 41_003, 47, 66, onPlain(3, WHITE));
        String bottomRight = collect("RickMap: Bottom Right", 41_004, 51, 66, onPlain(4, WHITE));

        List<NamePieces.Found> found = NamePieces.find(cache.pictures(), detector);

        assertEquals(1, found.size());
        assertEquals(
                new Piece.Layout(2, 2, cells(topLeft, topRight, bottomLeft, bottomRight)),
                found.getFirst().layout());
        assertEquals("RickMap", found.getFirst().name());
        assertTrue(cache.seeNamePiece(found.getFirst(), 1_000));
        Piece rick = cache.piece(found.getFirst().layout().key());
        assertEquals(new Picture.Seen(Picture.Kind.FRAME, 47, 70, 70, Position.OVERWORLD), rick.seen());
        assertEquals(Picture.Kind.FRAME, cache.picture(bottomRight).seen().kind());
    }

    @Test
    void namesThatSayTheWholeGridWinOverAWallThatHangsItOtherwise() {
        cache = new MapArtCache(folder, Runnable::run);
        // In the shop they hang side by side; their names say 0-0 over 0-1
        String top = collect("0-0 MOON GALAXY", 28_646, -69, 53, cut(10, 0, 0));
        String bottom = collect("0-1 MOON GALAXY", 28_689, -68, 53, cut(10, 0, 1));
        Piece.Layout sideBySide = new Piece.Layout(2, 1, cells(top, bottom));
        assertTrue(
                cache.seePiece(new PieceDetector.Found(sideBySide, "MOON GALAXY", -69, 53, 70), Position.OVERWORLD, 0));

        NamePieces.Found byNames = NamePieces.find(cache.pictures(), detector).getFirst();

        assertEquals(new Piece.Layout(1, 2, cells(top, bottom)), byNames.layout());
        assertTrue(byNames.decisive());
        assertTrue(cache.seeNamePiece(byNames, 1_000));
        assertNull(cache.piece(sideBySide.key()));
        // Seen on the wall again: still not kept
        assertFalse(cache.seePiece(
                new PieceDetector.Found(sideBySide, "MOON GALAXY", -69, 53, 70), Position.OVERWORLD, 2_000));
        assertEquals(Piece.Source.NAME, cache.pieces().getFirst().source());
        cache.save();
        assertTrue(new MapArtCache(folder, Runnable::run)
                .piece(byNames.layout().key())
                .namesDecide());
    }

    @Test
    void aFrameThatWasEmptyMakesTheWallWholeWhenItsMapComes() {
        cache = new MapArtCache(folder, Runnable::run);
        byte[] tl = cut(11, 0, 0);
        byte[] tr = cut(11, 1, 0);
        byte[] bl = cut(11, 0, 1);
        byte[] br = cut(11, 1, 1);
        List<PieceDetector.Frame> before =
                List.of(empty(0, 71), map(1, 71, "", 2, tr), map(0, 70, "", 3, bl), map(1, 70, "", 4, br));
        PieceDetector.Found part = detector.find(before).getFirst();
        assertEquals(3, part.layout().maps());
        assertTrue(cache.seePiece(part, Position.OVERWORLD, 0));
        cache.pieceSent(part.layout().key(), cache.piece(part.layout().key()).seen(), true, 1_000);

        List<PieceDetector.Frame> after = new ArrayList<>(before);
        after.set(0, map(0, 71, "", 1, tl));
        PieceDetector.Found whole = detector.find(after).getFirst();

        assertEquals(4, whole.layout().maps());
        assertTrue(cache.seePiece(whole, Position.OVERWORLD, 2_000));
        assertNull(cache.piece(part.layout().key()));
        assertTrue(cache.piece(whole.layout().key()).needsSending());
        assertEquals(
                List.of(whole.layout().key()),
                cache.pieces().stream().map(Piece::key).toList());
        assertEquals(List.of("#1", "#2", "#3", "#4"), List.copyOf(whole.layout().hashes()));
    }
}
