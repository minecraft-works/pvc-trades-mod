package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

class PieceDetectorTest {
    /** Without the pictures' colours every seam is unclear: maps made together (ids close) join. */
    private static final PieceDetector DETECTOR = new PieceDetector(index -> index, hash -> null);

    private static PieceDetector.Frame map(int x, int y, int z, String facing, String hash, int rotation, String name) {
        return new PieceDetector.Frame(x, y, z, facing, hash, false, rotation, name, 1);
    }

    private static PieceDetector.Frame empty(int x, int y, int z, String facing) {
        return new PieceDetector.Frame(x, y, z, facing, null, false, 0, "", 0);
    }

    private static List<Piece.@Nullable Cell> cells(Piece.@Nullable Cell... cells) {
        return Arrays.asList(cells);
    }

    @Test
    void readsAWallRowByRowFromTheTopLeftAsSeenFacingIt() {
        // Facing west: the player looks east, with south (+z) on the right
        List<PieceDetector.Frame> frames = List.of(
                map(10, 65, 1, "west", "b", 5, "Sunset"),
                map(10, 65, 0, "west", "a", 0, "Sunset"),
                empty(10, 64, 0, "west"),
                map(10, 64, 1, "west", "c", 3, "Sunset 2"));

        List<PieceDetector.Found> found = DETECTOR.find(frames);

        assertEquals(1, found.size());
        PieceDetector.Found wall = found.getFirst();
        assertEquals(
                new Piece.Layout(
                        2, 2, cells(new Piece.Cell("a", 0), new Piece.Cell("b", 1), null, new Piece.Cell("c", 3))),
                wall.layout());
        assertEquals("Sunset", wall.name());
        assertEquals(List.of(10, 65, 0), List.of(wall.x(), wall.y(), wall.z()));
    }

    @Test
    void theRightOfAWallIsTheFacingTurnedCounterClockwise() {
        Piece.Layout ab = new Piece.Layout(2, 1, cells(new Piece.Cell("a", 0), new Piece.Cell("b", 0)));
        // North: looked at southwards, west on the right; south: east; east: north
        for (List<PieceDetector.Frame> wall : List.of(
                List.of(map(2, 70, 5, "north", "b", 0, ""), map(3, 70, 5, "north", "a", 0, "")),
                List.of(map(4, 70, 6, "south", "b", 0, ""), map(3, 70, 6, "south", "a", 0, "")),
                List.of(map(7, 70, 1, "east", "b", 0, ""), map(7, 70, 2, "east", "a", 0, "")))) {
            List<PieceDetector.Found> found = DETECTOR.find(wall);
            assertEquals(1, found.size(), wall.toString());
            assertEquals(ab, found.getFirst().layout(), wall.toString());
            assertEquals(70, found.getFirst().y());
        }
        PieceDetector.Found north = DETECTOR.find(
                        List.of(map(2, 70, 5, "north", "b", 0, ""), map(3, 70, 5, "north", "a", 0, "")))
                .getFirst();
        assertEquals(List.of(3, 70, 5), List.of(north.x(), north.y(), north.z()));
    }

    @Test
    void leavesOutWhatIsNoLargerPicture() {
        List<PieceDetector.Frame> frames = new ArrayList<>(List.of(
                // One map alone
                map(0, 70, 0, "south", "a", 0, ""),
                // Two maps with a gap
                map(0, 70, 10, "south", "a", 0, ""),
                map(2, 70, 10, "south", "b", 0, ""),
                // Side by side but facing other ways, or on other planes
                map(0, 80, 0, "south", "a", 0, ""),
                map(1, 80, 0, "north", "b", 0, ""),
                map(0, 90, 0, "south", "a", 0, ""),
                map(1, 90, 1, "south", "b", 0, ""),
                // A wall whose map hasn't come yet
                map(0, 100, 0, "south", "a", 0, ""),
                new PieceDetector.Frame(1, 100, 0, "south", null, true, 0, "", 2)));
        // Wider than 16 frames
        for (int x = 0; x < Piece.MAX_SIDE + 1; x++) {
            frames.add(map(x, 120, 0, "south", "h" + x, 0, ""));
        }

        assertTrue(DETECTOR.find(frames).isEmpty());
    }

    @Test
    void theSameWallGivesTheSameKeyWhateverTheOrderOfItsFrames() {
        List<PieceDetector.Frame> frames =
                List.of(map(0, 70, 0, "south", "a", 0, ""), map(1, 70, 0, "south", "b", 4, ""));
        List<PieceDetector.Frame> reversed = List.of(frames.get(1), frames.get(0));

        assertEquals(
                DETECTOR.find(frames).getFirst().layout().key(),
                DETECTOR.find(reversed).getFirst().layout().key());
    }

    /** A wall of maps of noise, side × side, and the pictures' colours. */
    private static List<PieceDetector.Frame> noiseWall(int side, Map<String, byte[]> colors) {
        Random random = new Random(side);
        List<PieceDetector.Frame> frames = new ArrayList<>();
        for (int column = 0; column < side; column++) {
            for (int row = 0; row < side; row++) {
                byte[] picture = new byte[MapColors.SIZE];
                for (int i = 0; i < picture.length; i++) {
                    picture[i] = (byte) (4 + random.nextInt(200));
                }
                String hash = "h" + column + "/" + row;
                colors.put(hash, picture);
                frames.add(new PieceDetector.Frame(column, 70 + row, 0, "south", hash, false, 0, "", 100 + column));
            }
        }
        return frames;
    }

    @Test
    void aRunWorksOutSoManySeamsTheNextOnesTheRest() {
        Map<String, byte[]> colors = new HashMap<>();
        List<PieceDetector.Frame> wall = noiseWall(5, colors);
        PieceDetector detector = new PieceDetector(index -> index, colors::get);
        List<PieceDetector.Found> whole = new PieceDetector(index -> index, colors::get).find(wall);

        // 5 × 5 maps: 40 seams
        detector.startRun();
        detector.find(wall);
        assertFalse(detector.endRun());
        detector.startRun();
        List<PieceDetector.Found> found = detector.find(wall);
        assertTrue(detector.endRun());
        assertEquals(whole, found);
    }

    @Test
    void afterSeveralRunsThatLeftSeamsOutOneWorksThemAllOut() {
        Map<String, byte[]> colors = new HashMap<>();
        List<PieceDetector.Frame> wall = noiseWall(Piece.MAX_SIDE, colors);
        PieceDetector detector = new PieceDetector(index -> index, colors::get);

        int runs = 0;
        boolean complete = false;
        while (!complete) {
            detector.startRun();
            detector.find(wall);
            complete = detector.endRun();
            runs++;
        }

        assertEquals(SeamJoiner.LIMITED_RUNS + 1, runs);
    }
}
