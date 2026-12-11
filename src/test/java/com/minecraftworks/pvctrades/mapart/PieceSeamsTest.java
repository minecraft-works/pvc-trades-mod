package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** The seam rules with made-up pictures: what continues across a seam is one picture, what doesn't isn't. */
class PieceSeamsTest {
    private static final int SIDE = MapEdges.SIDE;
    private static final int LAST = SIDE - 1;
    private static final int BORDER = 10;

    /** Colours far apart for every index used here (4–63): only the same index is near. */
    private static int rgb(int index) {
        return (index % 4 * 80) << 16 | (index / 4 % 4 * 80) << 8 | (index / 16 % 4 * 80);
    }

    private final Map<String, byte[]> pictures = new HashMap<>();
    private final PieceDetector detector = new PieceDetector(PieceSeamsTest::rgb, pictures::get);

    /** One picture over several maps: stripes going down to the right, so most pixels continue across any seam. */
    private static byte[] cut(int column, int row) {
        byte[] colors = new byte[MapColors.SIZE];
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                int bigX = column * SIDE + x;
                int bigY = row * SIDE + y;
                colors[y * SIDE + x] = (byte) (4 + (bigX + bigY) / 16 % 50);
            }
        }
        return colors;
    }

    private static byte[] noise(long seed) {
        Random random = new Random(seed);
        byte[] colors = new byte[MapColors.SIZE];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = (byte) (4 + random.nextInt(60));
        }
        return colors;
    }

    /** A sign: a plain border all round, its words (noise) inside. */
    private static byte[] sign(long seed) {
        byte[] colors = noise(seed);
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                if (x < 4 || y < 4 || x > LAST - 4 || y > LAST - 4) {
                    colors[y * SIDE + x] = BORDER;
                }
            }
        }
        return colors;
    }

    /** The stored map that, turned a quarter clockwise in its frame, shows {@code shown}. */
    private static byte[] turnedBack(byte[] shown) {
        byte[] stored = new byte[MapColors.SIZE];
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                stored[y * SIDE + x] = shown[x * SIDE + (LAST - y)];
            }
        }
        return stored;
    }

    private String add(String name, byte[] colors) {
        pictures.put(name, colors);
        return name;
    }

    /** A frame facing south: x grows to the right as seen, y up. */
    private static PieceDetector.Frame frame(int x, int y, String hash, int rotation, int mapId, String name) {
        return new PieceDetector.Frame(x, y, 0, "south", hash, false, rotation, name, mapId);
    }

    private static List<Piece.@Nullable Cell> cells(Piece.@Nullable Cell... cells) {
        return Arrays.asList(cells);
    }

    @Test
    void oneImageCutIntoFourIsOnePiece() {
        List<PieceDetector.Frame> wall = List.of(
                frame(0, 71, add("tl", cut(0, 0)), 0, 1, ""),
                frame(1, 71, add("tr", cut(1, 0)), 0, 1_000, ""),
                frame(0, 70, add("bl", cut(0, 1)), 0, 2_000, ""),
                frame(1, 70, add("br", cut(1, 1)), 0, 3_000, ""));

        List<PieceDetector.Found> found = detector.find(wall);

        assertEquals(1, found.size());
        assertEquals(
                new Piece.Layout(
                        2,
                        2,
                        cells(
                                new Piece.Cell("tl", 0),
                                new Piece.Cell("tr", 0),
                                new Piece.Cell("bl", 0),
                                new Piece.Cell("br", 0))),
                found.getFirst().layout());
    }

    @Test
    void unrelatedPicturesSideBySideAreNoPieceWhateverTheirIds() {
        List<PieceDetector.Frame> wall = List.of(
                frame(0, 71, add("a", noise(1)), 0, 1, ""),
                frame(1, 71, add("b", noise(2)), 0, 2, ""),
                frame(0, 70, add("c", noise(3)), 0, 3, ""),
                frame(1, 70, add("d", noise(4)), 0, 4, ""));

        assertTrue(detector.find(wall).isEmpty());
    }

    @Test
    void plainEdgesJoinOnlyMapsMadeTogetherOrNamedAlike() {
        add("left", sign(1));
        add("right", sign(2));

        // Two signs, made far apart: their plain borders say nothing
        assertTrue(detector.find(List.of(frame(0, 70, "left", 0, 31_986, ""), frame(1, 70, "right", 0, 9, "")))
                .isEmpty());
        // Made one after the other, as the halves of one sign are
        assertEquals(
                1,
                detector.find(List.of(frame(0, 70, "left", 0, 31_986, ""), frame(1, 70, "right", 0, 31_987, "")))
                        .size());
        // Named alike
        assertEquals(
                1,
                detector.find(List.of(frame(0, 70, "left", 0, 5, "Inn"), frame(1, 70, "right", 0, 9_000, "Inn ")))
                        .size());
    }

    @Test
    void aSeamThatDoesNotContinueSplitsTheWall() {
        List<PieceDetector.Frame> wall = List.of(
                frame(0, 70, add("a", cut(0, 0)), 0, 1, ""),
                frame(1, 70, add("b", cut(1, 0)), 0, 2, ""),
                frame(2, 70, add("c", noise(7)), 0, 3, ""));

        List<PieceDetector.Found> found = detector.find(wall);

        assertEquals(1, found.size());
        assertEquals(
                new Piece.Layout(2, 1, cells(new Piece.Cell("a", 0), new Piece.Cell("b", 0))),
                found.getFirst().layout());
    }

    @Test
    void aTurnedMapIsComparedAsItHangs() {
        add("left", cut(0, 0));
        add("right", turnedBack(cut(1, 0)));

        List<PieceDetector.Found> turned =
                detector.find(List.of(frame(0, 70, "left", 0, 1, ""), frame(1, 70, "right", 1, 9_000, "")));

        assertEquals(1, turned.size());
        assertEquals(
                new Piece.Layout(2, 1, cells(new Piece.Cell("left", 0), new Piece.Cell("right", 1))),
                turned.getFirst().layout());
        assertTrue(detector.find(List.of(frame(0, 70, "left", 0, 1, ""), frame(1, 70, "right", 0, 9_000, "")))
                .isEmpty());
    }

    @Test
    void aPieceFoundBeforeTheSeamRulesIsCheckedAgain() {
        add("a", cut(0, 0));
        add("b", cut(1, 0));
        add("x", noise(1));
        add("y", noise(2));
        Map<String, Integer> ids = Map.of("a", 1, "b", 2, "x", 10, "y", 9_000);

        assertTrue(detector.holdsTogether(
                new Piece.Layout(2, 1, cells(new Piece.Cell("a", 0), new Piece.Cell("b", 0))), ids::get, hash -> ""));
        assertFalse(detector.holdsTogether(
                new Piece.Layout(2, 1, cells(new Piece.Cell("x", 0), new Piece.Cell("y", 0))), ids::get, hash -> ""));
        // Its maps no longer collected: unknown ids don't hold it together
        assertFalse(detector.holdsTogether(
                new Piece.Layout(2, 1, cells(new Piece.Cell("p", 0), new Piece.Cell("q", 0))),
                hash -> null,
                hash -> ""));
    }

    @Test
    void readsTheEdgesAsTheMapHangs() {
        byte[] shown = cut(1, 0);
        byte[] stored = turnedBack(shown);

        for (int y = 0; y < SIDE; y += 17) {
            for (int x = 0; x < SIDE; x += 13) {
                assertEquals(shown[y * SIDE + x], stored[MapEdges.source(x, y, 1)]);
            }
        }
        MapEdges.Seam plain = MapEdges.seam(sign(1), 0, sign(2), 0, true, PieceSeamsTest::rgb);
        assertFalse(plain.informative());
        assertEquals(1.0, plain.continuity());
        assertEquals(0, MapEdges.source(0, 0, 4));
    }

    /** A map turned half round: as it is stored when it hangs upside down. */
    private static byte[] halfRound(byte[] shown) {
        byte[] stored = new byte[MapColors.SIZE];
        for (int i = 0; i < stored.length; i++) {
            stored[i] = shown[stored.length - 1 - i];
        }
        return stored;
    }

    @Test
    void aFloorOrCeilingIsReadTheWayItsNamesSay() {
        // BIF Logo in the Nether: four frames on one plane, TL at 54, -33; seen from above x grows to the right,
        // z down, so the logo lies upside down that way
        add("tl", halfRound(cut(0, 0)));
        add("tr", halfRound(cut(1, 0)));
        add("bl", halfRound(cut(0, 1)));
        add("br", halfRound(cut(1, 1)));
        for (String facing : List.of("up", "down")) {
            List<PieceDetector.Frame> floor = List.of(
                    new PieceDetector.Frame(54, 63, -33, facing, "tl", false, 0, "BIF Logo TL", 1),
                    new PieceDetector.Frame(53, 63, -33, facing, "tr", false, 0, "BIF Logo TR", 900),
                    new PieceDetector.Frame(54, 63, -34, facing, "bl", false, 0, "BIF Logo BL", 1_800),
                    new PieceDetector.Frame(53, 63, -34, facing, "br", false, 0, "BIF Logo BR", 2_700));

            List<PieceDetector.Found> found = detector.find(floor);

            assertEquals(1, found.size(), facing);
            assertEquals(
                    new Piece.Layout(
                            2,
                            2,
                            cells(
                                    new Piece.Cell("tl", 2),
                                    new Piece.Cell("tr", 2),
                                    new Piece.Cell("bl", 2),
                                    new Piece.Cell("br", 2))),
                    found.getFirst().layout(),
                    facing);
            assertEquals("BIF Logo", found.getFirst().name());
            assertEquals(
                    List.of(54, 63, -33),
                    List.of(
                            found.getFirst().x(),
                            found.getFirst().y(),
                            found.getFirst().z()));
        }
        // Unrelated maps on a floor stay apart
        add("x", noise(5));
        add("y", noise(6));
        assertTrue(detector.find(List.of(
                        new PieceDetector.Frame(0, 63, 0, "up", "x", false, 0, "", 1),
                        new PieceDetector.Frame(1, 63, 0, "up", "y", false, 1, "", 2)))
                .isEmpty());
    }
}
