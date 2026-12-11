package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

/**
 * Unlocked maps that hang: older shops hang map art that was never locked (the build it shows still stands), plazas
 * hang walls of area maps. They are collected, known by their map id; when a map changes, its new picture takes the
 * old one's place.
 */
class UnlockedMapTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 60, 70, -3450, Position.OVERWORLD);
    private static final int BORDER = 4;
    private static final int PLAIN = 4;
    private static final String[] ROWS = {"Top", "Middle", "Bottom"};
    private static final String[] COLUMNS = {"Left", "Center", "Right"};

    @TempDir
    Path folder;

    /** A picture of its own inside a plain border: its edges say nothing about its neighbours. */
    private static byte[] picture(int seed) {
        byte[] colors = new byte[MapColors.SIZE];
        for (int i = 0; i < colors.length; i++) {
            int x = i % MapEdges.SIDE;
            int y = i / MapEdges.SIDE;
            boolean border = x < BORDER || y < BORDER || x >= MapEdges.SIDE - BORDER || y >= MapEdges.SIDE - BORDER;
            colors[i] = (byte) (border ? PLAIN : 8 + (i / 16 + seed * 7) % 50);
        }
        return colors;
    }

    private static MapArtCache.Sighting sighting(byte[] colors, int mapId, String name) {
        return new MapArtCache.Sighting(MapColors.hash(colors), mapId, name, FRAME);
    }

    @Test
    void everyHangingMapIsCollectedButAnExplorersMapInTheInventoryNot() {
        assertTrue(MapArtCache.collects(true, false, false, ""));
        assertTrue(MapArtCache.collects(false, true, false, ""));
        // In a frame or on a display it only changes while someone holds it where it maps: shown, not used
        assertTrue(MapArtCache.collects(false, false, true, "RickMap: Bottom Left"));
        assertTrue(MapArtCache.collects(false, false, true, ""));
        assertTrue(MapArtCache.collects(false, false, false, "RickMap: Bottom Left"));
        // An unnamed unlocked map in the inventory: an explorer's map in use
        assertFalse(MapArtCache.collects(false, false, false, ""));
        assertFalse(MapArtCache.collects(false, false, false, "  "));
    }

    @Test
    void anUnlockedMapThatChangesReplacesItsPicture() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        byte[] before = picture(1);
        byte[] after = picture(2);
        assertTrue(cache.seeUnlocked(sighting(before, 7, "RickMap: Bottom Left"), before, 0));
        assertTrue(cache.picture(MapColors.hash(before)).isUnlocked());
        cache.sent(MapColors.hash(before), null, true, 500);
        cache.save();
        assertTrue(Files.exists(folder.resolve("pictures").resolve(MapColors.hash(before) + ".bin")));

        assertFalse(cache.seeUnlocked(sighting(before, 7, "RickMap: Bottom Left"), before, 1_000));
        assertTrue(cache.seeUnlocked(sighting(after, 7, "RickMap: Bottom Left"), after, 2_000));

        assertEquals(1, cache.pictures().size());
        assertNull(cache.picture(MapColors.hash(before)));
        assertFalse(Files.exists(folder.resolve("pictures").resolve(MapColors.hash(before) + ".bin")));
        Picture now = cache.byMapId(7);
        assertEquals(MapColors.hash(after), now.hash());
        assertEquals("RickMap: Bottom Left", now.name());
        assertTrue(now.isUnlocked());
        assertTrue(now.needsSending());
        assertArrayEquals(after, cache.colors(now.hash()));
        cache.save();
        assertTrue(new MapArtCache(folder, Runnable::run).byMapId(7).isUnlocked());
    }

    @Test
    void aPictureAnotherMapStillShowsStays() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        byte[] before = picture(1);
        byte[] after = picture(2);
        cache.seeUnlocked(sighting(before, 7, "Old Shop Art"), before, 0);
        // A copy of the map as it was, locked, elsewhere
        cache.see(sighting(before, 8, "Old Shop Art"), before, 0);

        cache.seeUnlocked(sighting(after, 7, "Old Shop Art"), after, 1_000);

        assertEquals(2, cache.pictures().size());
        assertEquals(
                List.of(8), List.copyOf(cache.picture(MapColors.hash(before)).mapIds()));
        assertEquals(MapColors.hash(after), cache.byMapId(7).hash());
        // A locked map is known by its picture: the same map id with another picture is just another picture
        byte[] locked = picture(3);
        cache.see(sighting(locked, 9, ""), locked, 0);
        cache.seeUnlocked(sighting(picture(4), 9, "Renamed"), picture(4), 2_000);
        assertEquals(4, cache.pictures().size());
    }

    private static List<Piece.@Nullable Cell> cells(List<String> hashes) {
        List<Piece.@Nullable Cell> cells = new ArrayList<>();
        for (String hash : hashes) {
            cells.add(new Piece.Cell(hash, 0));
        }
        return cells;
    }

    @Test
    void rickMapsNamesMakeTheThreeByThreeAndItsWallJoinsAsALockedOne() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        List<String> hashes = new ArrayList<>();
        List<PieceDetector.Frame> wall = new ArrayList<>();
        int seed = 10;
        for (int row = 0; row < ROWS.length; row++) {
            for (int column = 0; column < COLUMNS.length; column++) {
                byte[] colors = picture(seed);
                String name = "RickMap: " + ROWS[row] + " " + COLUMNS[column];
                cache.seeUnlocked(sighting(colors, seed, name), colors, 0);
                hashes.add(MapColors.hash(colors));
                // Hung in a shop facing south, ids far apart, edges that don't go on: joined as one series
                wall.add(new PieceDetector.Frame(
                        60 + column, 71 - row, -3450, "south", MapColors.hash(colors), false, 0, name, seed * 1_000));
                seed++;
            }
        }
        PieceDetector detector = new PieceDetector(index -> index * 0x010101, cache::colors);

        List<NamePieces.Found> byNames = NamePieces.find(cache.pictures(), detector);
        List<PieceDetector.Found> onTheWall = detector.find(wall);

        assertEquals(1, byNames.size());
        assertEquals("RickMap", byNames.getFirst().name());
        assertEquals(new Piece.Layout(3, 3, cells(hashes)), byNames.getFirst().layout());
        assertEquals(1, onTheWall.size());
        assertEquals(new Piece.Layout(3, 3, cells(hashes)), onTheWall.getFirst().layout());
        assertEquals("RickMap", onTheWall.getFirst().name());
        assertEquals(
                Arrays.asList(60, 71, -3450),
                List.of(
                        onTheWall.getFirst().x(),
                        onTheWall.getFirst().y(),
                        onTheWall.getFirst().z()));
    }
}
