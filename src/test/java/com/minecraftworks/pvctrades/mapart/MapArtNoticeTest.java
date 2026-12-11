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

class MapArtNoticeTest {
    @TempDir
    Path folder;

    @Test
    void waitsForMoreThenSpeaksAtMostEveryHalfMinute() {
        MapArtNotice notice = new MapArtNotice();

        notice.arrived(List.of(), 0);
        assertFalse(notice.isWaiting());
        notice.arrived(List.of("a"), 1_000);
        notice.arrived(List.of("b", "c"), 4_000);
        assertTrue(notice.isWaiting());
        assertEquals(MapArtNotice.Due.NONE, notice.due(5_999));
        assertEquals(Set.of("a", "b", "c"), notice.due(6_000).pictures());
        assertFalse(notice.isWaiting());

        notice.arrived(List.of("d"), 7_000);
        assertEquals(MapArtNotice.Due.NONE, notice.due(20_000));
        assertEquals(MapArtNotice.Due.NONE, notice.due(35_999));
        assertEquals(Set.of("d"), notice.due(36_000).pictures());

        notice.arrived(List.of("e"), 40_000);
        notice.clear();
        assertEquals(MapArtNotice.Due.NONE, notice.due(100_000));
    }

    @Test
    void countsTheNewPicturesForSaleAsTheCacheHasThemNow() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        Picture.Seen frame = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);
        Link shelf = Link.map(new Position(1, 64, 0, Position.OVERWORLD), "Shelf", Link.Source.NAME);
        List<String> hashes = new ArrayList<>();
        for (int seed = 1; seed <= 4; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (4 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed, "", frame), colors, 0);
            hashes.add(hash);
        }
        cache.link(hashes.get(0), shelf, 0);
        cache.link(hashes.get(1), shelf, 0);
        cache.forget(hashes.get(3), 0);
        assertEquals("3 new map art pictures (2 for sale here).", MapArtNotice.text(cache, due(hashes, List.of())));

        // What the website shows already is left out
        cache.sent(hashes.get(1), shelf, true, 0);
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(hashes.get(1)), Set.of()), 0);
        assertEquals("2 new map art pictures (1 for sale here).", MapArtNotice.text(cache, due(hashes, List.of())));
        assertNull(MapArtNotice.text(cache, due(List.of(hashes.get(3)), List.of())));
    }

    @Test
    void saysHowManyAreNewAndHowManyToAdd() {
        assertEquals("6 new map art pictures (4 for sale here).", MapArtNotice.text(6, 0, 4));
        assertEquals("1 new map art picture.", MapArtNotice.text(1, 0, 0));
        assertEquals("6 new map art pictures (1 larger picture, 4 for sale here).", MapArtNotice.text(6, 1, 4));
        assertEquals("2 new map art pictures (2 larger pictures).", MapArtNotice.text(2, 2, 0));
    }

    @Test
    void aLargerPictureCountsOnceAndItsMapsNotAgain() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        Picture.Seen frame = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);
        List<String> hashes = new ArrayList<>();
        for (int seed = 1; seed <= 3; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (4 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed, "", frame), colors, 0);
            hashes.add(hash);
        }
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 0)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);
        MapArtNotice notice = new MapArtNotice();
        notice.arrived(hashes, 0);
        notice.arrivedPieces(List.of(wall.key()), 1_000);

        MapArtNotice.Due due = notice.due(MapArtNotice.WAIT_MS);

        assertEquals(Set.of(wall.key()), due.pieces());
        assertEquals("2 new map art pictures (1 larger picture).", MapArtNotice.text(cache, due));
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(), Set.of(wall.key())), 0);
        // On the website already: told as its maps, which the website lists on their own
        assertEquals("3 new map art pictures.", MapArtNotice.text(cache, due));
    }

    private static MapArtNotice.Due due(List<String> pictures, List<String> pieces) {
        return new MapArtNotice.Due(Set.copyOf(pictures), Set.copyOf(pieces));
    }
}
