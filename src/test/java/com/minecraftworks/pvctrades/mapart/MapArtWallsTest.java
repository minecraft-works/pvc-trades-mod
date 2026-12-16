package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

/** Larger pictures found with the pictures' colours read off the client thread. */
class MapArtWallsTest {
    private static final int SIDE = MapEdges.SIDE;
    private static final Position PLAYER = new Position(0, 70, 3, Position.OVERWORLD);

    @TempDir
    Path folder;

    private final Deque<Runnable> clientThread = new ArrayDeque<>();

    /** Colours far apart for every index used here (4–63): only the same index is near. */
    private static int rgb(int index) {
        return (index % 4 * 80) << 16 | (index / 4 % 4 * 80) << 8 | (index / 16 % 4 * 80);
    }

    /** One picture over several maps: stripes going down to the right, so most pixels continue across any seam. */
    private static byte[] cut(int column, int row) {
        byte[] colors = new byte[MapColors.SIZE];
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                colors[y * SIDE + x] = (byte) (4 + (column * SIDE + x + row * SIDE + y) / 16 % 50);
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

    private MapArtWalls walls(MapArtCache cache) {
        MapArtColors colors =
                new MapArtColors(cache::unsaved, new MapArtFiles(folder, Runnable::run)::read, clientThread::add);
        return new MapArtWalls(cache, MapArtWallsTest::rgb, new ColorBatch(colors));
    }

    private void runClientThread() {
        while (!clientThread.isEmpty()) {
            clientThread.poll().run();
        }
    }

    /** A map in a frame on a wall facing south, remembered. */
    private static String hang(MapArtCache cache, byte[] colors, int x, int mapId) {
        String hash = MapColors.hash(colors);
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, x, 70, 0, Position.OVERWORLD);
        cache.see(new MapArtCache.Sighting(hash, mapId, "", seen), colors, 0);
        cache.rememberFrame(new FrameMemory.Frame(Position.OVERWORLD, x, 70, 0, "south", 0, hash, mapId, "", 0), 0);
        return hash;
    }

    private static String carry(MapArtCache cache, byte[] colors, int mapId, String name) {
        String hash = MapColors.hash(colors);
        Picture.Seen seen = new Picture.Seen(Picture.Kind.INVENTORY, 0, 70, 0, Position.OVERWORLD);
        cache.see(new MapArtCache.Sighting(hash, mapId, name, seen), colors, 0);
        return hash;
    }

    /** The cache saved and opened again: its pictures only on disk. */
    private MapArtCache reopened(MapArtCache cache) {
        cache.save();
        return Caches.open(folder);
    }

    @Test
    void aWallIsFoundOnceItsPicturesWereRead() {
        MapArtCache before = Caches.open(folder);
        // Ids far apart: only the seam joins them
        hang(before, cut(0, 0), 0, 1);
        hang(before, cut(1, 0), 1, 5_000);
        MapArtCache cache = reopened(before);
        MapArtWalls walls = walls(cache);

        assertEquals(List.of(), walls.find(PLAYER, List.of(), true, List.of(), 1_000));
        assertTrue(cache.pieces().isEmpty());
        runClientThread();
        List<String> found = walls.find(PLAYER, List.of(), true, List.of(), 2_000);

        assertEquals(1, found.size());
        assertEquals(2, cache.pieces().getFirst().layout().maps());
        // The frames didn't change: not looked for again for a while, nor while only a trade window was looked at
        assertEquals(List.of(), walls.find(PLAYER, List.of(), true, List.of(), 3_000));
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(), 20_000));
        assertEquals(List.of(), walls.find(PLAYER, List.of(), true, List.of(), 20_000));
        assertEquals(1, cache.pieces().size());
    }

    @Test
    void aWallWaitsForAFramesPictureStillComing() {
        MapArtCache cache = Caches.open(folder);
        hang(cache, cut(0, 0), 0, 1);
        hang(cache, cut(1, 0), 1, 5_000);
        MapArtWalls walls = walls(cache);
        List<PieceDetector.Frame> coming =
                List.of(new PieceDetector.Frame(2, 70, 0, "south", null, true, 0, "", 5_001));

        assertEquals(List.of(), walls.find(PLAYER, coming, true, List.of(), 0));
        hang(cache, cut(2, 0), 2, 5_001);
        List<String> found = walls.find(PLAYER, List.of(), true, List.of(), 1_000);

        assertEquals(1, found.size());
        assertEquals(3, cache.pieces().getFirst().layout().maps());
    }

    @Test
    void aForgottenPictureLeavesAGapInTheWall() throws Exception {
        MapArtCache before = Caches.open(folder);
        String forgotten = hang(before, cut(0, 0), 0, 1);
        hang(before, cut(1, 0), 1, 5_000);
        before.save();
        Path index = folder.resolve("index.json");
        String json = Files.readString(index);
        int at = json.indexOf(forgotten);
        Files.writeString(index, json.substring(0, at) + json.substring(at).replaceFirst("\"new\"", "\"forgotten\""));
        MapArtCache cache = Caches.open(folder);
        MapArtWalls walls = walls(cache);

        walls.find(PLAYER, List.of(), true, List.of(), 0);
        runClientThread();

        assertEquals(List.of(), walls.find(PLAYER, List.of(), true, List.of(), 1_000));
        assertTrue(cache.pieces().isEmpty());
    }

    @Test
    void largerPicturesWhoseMapsDoNotGoTogetherAreDroppedOnceOpened() {
        MapArtCache cache = Caches.open(folder);
        String left = carry(cache, noise(1), 1, "");
        String right = carry(cache, noise(2), 5_000, "");
        String whole = carry(cache, cut(0, 0), 7, "");
        String part = carry(cache, cut(1, 0), 8, "");
        Piece.Layout apart = new Piece.Layout(2, 1, Arrays.asList(new Piece.Cell(left, 0), new Piece.Cell(right, 0)));
        Piece.Layout together =
                new Piece.Layout(2, 1, Arrays.asList(new Piece.Cell(whole, 0), new Piece.Cell(part, 0)));
        cache.seePiece(new PieceDetector.Found(apart, "", 0, 70, 0), Position.OVERWORLD, 0);
        cache.seePiece(new PieceDetector.Found(together, "", 50, 70, 0), Position.OVERWORLD, 0);
        MapArtCache opened = reopened(cache);
        MapArtWalls walls = walls(opened);

        walls.find(PLAYER, List.of(), false, List.of(), 0);
        assertEquals(2, opened.pieces().size());
        runClientThread();
        walls.find(PLAYER, List.of(), false, List.of(), 1_000);

        assertEquals(
                List.of(together.key()),
                opened.pieces().stream().map(Piece::key).toList());
    }

    @Test
    void namesMakeALargerPictureOnceItsPicturesWereRead() {
        MapArtCache before = Caches.open(folder);
        carry(before, cut(0, 0), 1, "Napoleon 0_0");
        MapArtCache cache = reopened(before);
        MapArtWalls walls = walls(cache);
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(), 0));

        // The second map came: which way round its numbers go depends on the seams, so the first is read
        String second = carry(cache, cut(1, 0), 2, "Napoleon 1_0");
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(second), 1_000));
        runClientThread();
        List<String> made = walls.find(PLAYER, List.of(), false, List.of(), 2_000);

        assertEquals(1, made.size());
        Piece piece = cache.piece(made.getFirst());
        assertNotNull(piece);
        assertEquals("Napoleon", piece.name());
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(), 3_000));
    }

    @Test
    void onlyANewPictureWhoseNameSaysWhereItGoesReadsTheNames() {
        MapArtCache cache = Caches.open(folder);
        MapArtWalls walls = walls(cache);
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(), 0));
        carry(cache, cut(0, 0), 1, "Napoleon 0_0");
        String named = carry(cache, cut(1, 0), 2, "Napoleon 1_0");
        String plain = carry(cache, noise(3), 3, "Sunset");

        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(plain), 1_000));
        List<String> made = walls.find(PLAYER, List.of(), false, List.of(plain, named), 2_000);

        assertEquals(1, made.size());
    }

    @Test
    void aPictureNamedAfterItCameReadsTheNames() {
        MapArtCache cache = Caches.open(folder);
        MapArtWalls walls = walls(cache);
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(), 0));
        String first = carry(cache, cut(0, 0), 1, "Napoleon 0_0");
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(first), 1_000));
        // First seen unnamed (a copy without its name), then with it: not a new picture
        String second = carry(cache, cut(1, 0), 2, "");
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(second), 2_000));
        carry(cache, cut(1, 0), 2, "Napoleon 1_0");

        List<String> made = walls.find(PLAYER, List.of(), false, List.of(), 3_000);

        assertEquals(1, made.size());
        assertEquals(List.of(), walls.find(PLAYER, List.of(), false, List.of(), 4_000), "read once");
    }
}
