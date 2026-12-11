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
    void waitsForMoreThenSpeaksAtMostEveryTwoMinutes() {
        List<String> hashes = pictures(4);
        MapArtNotice notice = new MapArtNotice();

        notice.found(List.of(), List.of(), 0);
        assertNull(notice.due(cache, false, 10_000));
        notice.found(hashes.subList(0, 1), List.of(), 1_000);
        notice.found(hashes.subList(1, 3), List.of(), 4_000);
        assertNull(notice.due(cache, true, 5_999));
        assertEquals("Map art: 3 new, sending…", notice.due(cache, true, 6_000));

        notice.found(hashes.subList(3, 4), List.of(), 7_000);
        notice.sent(MapArtSendQueue.Outcome.PUBLISHED, 8_000);
        assertNull(notice.due(cache, false, 125_999));
        assertEquals("Map art: 1 new, 1 sent.", notice.due(cache, false, 126_000));

        notice.found(hashes, List.of(), 300_000);
        notice.clear();
        assertNull(notice.due(cache, false, 400_000));
    }

    @Test
    void countsWhatTheWebsiteLacksAndALargerPictureOnce() {
        List<String> hashes = pictures(3);
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(0), 0), new Piece.Cell(hashes.get(1), 0)));
        cache.seePiece(new PieceDetector.Found(wall, "", 0, 64, 0), Position.OVERWORLD, 0);
        MapArtNotice notice = new MapArtNotice();
        notice.found(hashes, List.of(wall.key()), 0);

        assertEquals("Map art: 2 new.", notice.due(cache, false, MapArtNotice.WAIT_MS));

        // On the website already: no news, and the next news isn't held back
        cache.sent(hashes.get(2), null, true, 0);
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(hashes.get(2)), Map.of()), 0);
        notice.found(List.of(hashes.get(2)), List.of(), 200_000);
        assertNull(notice.due(cache, false, 210_000));
        notice.sent(MapArtSendQueue.Outcome.FAILED, 211_000);
        assertEquals("Map art: 1 failed.", notice.due(cache, false, 216_000));
    }

    @Test
    void saysWhatWasFoundAndSentInOneShortLine() {
        assertEquals(
                "Map art: 12 new, 40 sent, 3 waiting for review, 2 failed, sending…",
                MapArtNotice.text(12, 40, 3, 2, true));
        assertEquals("Map art: 40 sent.", MapArtNotice.text(0, 40, 0, 0, false));
        assertNull(MapArtNotice.text(0, 0, 0, 0, true));
    }

    @Test
    void countsEachOutcome() {
        pictures(0);
        MapArtNotice notice = new MapArtNotice();
        notice.sent(MapArtSendQueue.Outcome.PUBLISHED, 0);
        notice.sent(MapArtSendQueue.Outcome.PUBLISHED, 0);
        notice.sent(MapArtSendQueue.Outcome.PENDING, 0);
        notice.sent(MapArtSendQueue.Outcome.FAILED, 0);

        assertEquals("Map art: 2 sent, 1 waiting for review, 1 failed.", notice.due(cache, false, 10_000));
    }
}
