package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.google.gson.JsonArray;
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
        MapArtCache cache = Caches.open(folder);
        cache.rememberFrame(frame(685, "a", 0), 0);
        cache.rememberFrame(frame(686, "b", 0), 0);
        cache.forgetFrame(Position.NETHER, 686, 81, -182, "south", 0);
        cache.save();

        assertEquals(1, Caches.open(folder).frames().size());

        Files.writeString(folder.resolve("index.json"), "{\"v\":1,\"pictures\":[]}");
        assertEquals(0, Caches.open(folder).frames().size());
    }

    @Test
    void piecesThatFallApartGoUnlessSent() {
        MapArtCache cache = Caches.open(folder);
        Piece.Layout sent = new Piece.Layout(2, 1, List.of(new Piece.Cell("a", 0), new Piece.Cell("b", 0)));
        Piece.Layout dropped = new Piece.Layout(2, 1, List.of(new Piece.Cell("e", 0), new Piece.Cell("f", 0)));
        for (Piece.Layout layout : List.of(sent, dropped)) {
            cache.seePiece(new PieceDetector.Found(layout, "", 0, 64, 0), Position.OVERWORLD, 0);
        }
        cache.pieceSent(sent.key(), cache.piece(sent.key()).seen(), true, 0);

        assertEquals(1, cache.dropPieces(piece -> true, 0));

        assertNull(cache.piece(dropped.key()));
        assertEquals(Picture.State.SENT, cache.piece(sent.key()).state());
    }

    private static FrameMemory.Frame at(int x, int z, String hash) {
        return new FrameMemory.Frame(Position.OVERWORLD, x, 70, z, "north", 0, hash, 1, "", 0);
    }

    private static int indexOf(List<FrameMemory.Frame> frames, int x, int z) {
        for (int i = 0; i < frames.size(); i++) {
            if (frames.get(i).x() == x && frames.get(i).z() == z) {
                return i;
            }
        }
        return -1;
    }

    @Test
    void findsTheFramesAroundInTheOrderTheyCame() {
        FrameMemory memory = new FrameMemory();
        Random random = new Random(3);
        List<FrameMemory.Frame> all = new ArrayList<>();
        for (int i = 0; i < 2_000; i++) {
            FrameMemory.Frame frame = at(random.nextInt(600) - 300, random.nextInt(600) - 300, "h" + i);
            memory.see(frame);
            // Another map in a frame keeps its place in the order
            int known = indexOf(all, frame.x(), frame.z());
            if (known < 0) {
                all.add(frame);
            } else {
                all.set(known, frame);
            }
        }
        // Gone, and back: it comes last
        FrameMemory.Frame back = all.getFirst();
        assertTrue(memory.forget(Position.OVERWORLD, back.x(), 70, back.z(), "north"));
        memory.see(back);
        all.remove(back);
        all.add(back);

        for (int i = 0; i < 100; i++) {
            double x = random.nextDouble() * 600 - 300;
            double z = random.nextDouble() * 600 - 300;
            double radius = i % 10 == 0 ? 1_000 : random.nextInt(100);
            List<FrameMemory.Frame> expected = all.stream()
                    .filter(frame -> Math.abs(frame.x() + 0.5 - x) <= radius
                            && Math.abs(70.5 - 70) <= radius
                            && Math.abs(frame.z() + 0.5 - z) <= radius)
                    .toList();
            assertEquals(expected, memory.near(Position.OVERWORLD, x, 70, z, radius));
        }
        assertEquals(List.of(), memory.near(Position.NETHER, 0, 70, 0, 1_000));
    }

    @Test
    void aSaveWritesAFrameAsBeforeUntilItChanges() {
        FrameMemory memory = new FrameMemory();
        memory.see(at(-17, 33, "a"));
        memory.see(at(5, 5, "b"));
        JsonArray first = memory.toJson();

        assertSame(first.get(0), memory.toJson().get(0));
        memory.see(new FrameMemory.Frame(
                Position.OVERWORLD, -17, 70, 33, "north", 0, "a", 1, "", FrameMemory.LAST_SEEN_STEP_MS));
        JsonArray again = memory.toJson();
        assertNotSame(first.get(0), again.get(0));
        assertEquals(
                FrameMemory.LAST_SEEN_STEP_MS,
                again.get(0).getAsJsonObject().get("last").getAsLong());
        assertSame(first.get(1), again.get(1));
    }
}
