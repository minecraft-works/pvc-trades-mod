package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

class MapArtNoticeTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);

    @TempDir
    Path folder;

    private MapArtCache cache;

    private List<String> pictures(int count) {
        cache = new MapArtCache(folder, Runnable::run);
        List<String> hashes = new ArrayList<>();
        for (int seed = 1; seed <= count; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (4 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed, "", FRAME), colors, 0);
            hashes.add(hash);
        }
        return hashes;
    }

    @Test
    void waitsForMoreThenSpeaksAtMostEveryHalfMinute() {
        List<String> hashes = pictures(8);
        MapArtNotice notice = new MapArtNotice();

        notice.found(List.of(), List.of(), 0);
        assertNull(notice.due(cache, 10_000));
        notice.found(hashes.subList(0, 3), List.of(), 1_000);
        notice.found(hashes.subList(3, 7), List.of(), 4_000);
        assertNull(notice.due(cache, 5_999));
        assertEquals("Map art: 7 new found (saved).", notice.due(cache, 6_000));

        notice.found(hashes.subList(7, 8), List.of(), 7_000);
        assertNull(notice.due(cache, 35_999));
        assertEquals("Map art: 1 new found (saved).", notice.due(cache, 36_000));

        notice.found(hashes, List.of(), 100_000);
        notice.clear();
        assertNull(notice.due(cache, 200_000));
    }

    @Test
    void countsWhatTheWebsiteLacksAndALargerPictureOnce() {
        List<String> hashes = pictures(3);
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 0)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);
        MapArtNotice notice = new MapArtNotice();
        notice.found(hashes, List.of(wall.key()), 0);

        assertEquals("Map art: 2 new found (saved).", notice.due(cache, MapArtNotice.WAIT_MS));

        // On the website already: no news, and the next news isn't held back by a line never shown
        cache.sent(hashes.get(2), null, true, 0);
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(hashes.get(2)), Map.of()), 0);
        notice.found(List.of(hashes.get(2)), List.of(), 100_000);
        assertNull(notice.due(cache, 110_000));
        notice.found(List.of(hashes.get(0)), List.of(), 111_000);
        assertEquals("Map art: 1 new found (saved).", notice.due(cache, 116_000));
    }
}
