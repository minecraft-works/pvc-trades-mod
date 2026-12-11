package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

class FrameMemoryTest {
    @TempDir
    Path folder;

    private static FrameMemory.Frame frame(int x, String hash, long seen) {
        return new FrameMemory.Frame(Position.NETHER, x, 81, -182, "south", 0, hash, 31_986 + x, "", seen);
    }

    @Test
    void remembersFramesSeenInDifferentLooksUntilTheyAreSeenEmpty() {
        FrameMemory memory = new FrameMemory();

        assertTrue(memory.see(frame(685, "a", 0)));
        long revision = memory.revision();
        // Seen again soon: nothing to save, the walls are the same
        assertFalse(memory.see(frame(685, "a", 1_000)));
        assertTrue(memory.see(frame(685, "a", FrameMemory.LAST_SEEN_STEP_MS)));
        assertEquals(revision, memory.revision());
        assertTrue(memory.see(frame(686, "b", 70_000)));
        assertEquals(2, memory.near(Position.NETHER, 685, 81, -180, 8).size());
        assertTrue(memory.near(Position.OVERWORLD, 685, 81, -180, 8).isEmpty());
        assertTrue(memory.near(Position.NETHER, 600, 81, -180, 8).isEmpty());
        // Another map in the same frame
        assertTrue(memory.see(frame(686, "c", 71_000)));
        assertEquals(2, memory.size());

        assertTrue(memory.forget(Position.NETHER, 686, 81, -182, "south"));
        assertFalse(memory.forget(Position.NETHER, 686, 81, -182, "south"));
        assertFalse(memory.has(Position.NETHER, 686, 81, -182, "south"));
        assertTrue(memory.has(Position.NETHER, 685, 81, -182, "south"));
        assertEquals(
                new PieceDetector.Frame(685, 81, -182, "south", "a", false, 0, "", 32_671),
                memory.near(Position.NETHER, 685, 81, -182, 1).getFirst().toDetector());
    }

    @Test
    void keepsTheFramesSeenLatest() {
        FrameMemory memory = new FrameMemory();
        for (int x = 0; x <= FrameMemory.MAX; x++) {
            memory.see(frame(x, "h" + x, 1_000 + x));
        }

        assertEquals(FrameMemory.MAX, memory.size());
        assertFalse(memory.has(Position.NETHER, 0, 81, -182, "south"));
        assertTrue(memory.has(Position.NETHER, FrameMemory.MAX, 81, -182, "south"));
    }

    @Test
    void theCacheKeepsItsFramesAndReadsAFileOfBeforeFrames() throws Exception {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        cache.rememberFrame(frame(685, "a", 0), 0);
        cache.rememberFrame(frame(686, "b", 0), 0);
        cache.forgetFrame(Position.NETHER, 686, 81, -182, "south", 0);
        cache.save();

        assertEquals(1, new MapArtCache(folder, Runnable::run).frames().size());

        Files.writeString(folder.resolve("index.json"), "{\"v\":1,\"pictures\":[]}");
        assertEquals(0, new MapArtCache(folder, Runnable::run).frames().size());
    }

    @Test
    void piecesThatFallApartGoUnlessSentOrForgotten() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        Piece.Layout sent = new Piece.Layout(2, 1, List.of(new Piece.Cell("a", 0), new Piece.Cell("b", 0)));
        Piece.Layout notOne = new Piece.Layout(2, 1, List.of(new Piece.Cell("c", 0), new Piece.Cell("d", 0)));
        Piece.Layout dropped = new Piece.Layout(2, 1, List.of(new Piece.Cell("e", 0), new Piece.Cell("f", 0)));
        for (Piece.Layout layout : List.of(sent, notOne, dropped)) {
            cache.seePiece(new PieceDetector.Found(layout, "", 0, 64, 0), Position.OVERWORLD, 0);
        }
        cache.pieceSent(sent.key(), cache.piece(sent.key()).seen(), true, 0);
        cache.forgetPiece(notOne.key(), 0);

        assertEquals(1, cache.dropPieces(piece -> true, 0));

        assertNull(cache.piece(dropped.key()));
        assertEquals(Picture.State.SENT, cache.piece(sent.key()).state());
        // "Not one picture" stays so, also when its wall is seen again
        assertFalse(cache.seePiece(new PieceDetector.Found(notOne, "", 0, 64, 0), Position.OVERWORLD, 1_000));
        assertNull(cache.piece(notOne.key()));
    }
}
