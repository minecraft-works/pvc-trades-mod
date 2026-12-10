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
        assertEquals(Set.of(), notice.due(5_999));
        assertEquals(Set.of("a", "b", "c"), notice.due(6_000));
        assertFalse(notice.isWaiting());

        notice.arrived(List.of("d"), 7_000);
        assertEquals(Set.of(), notice.due(20_000));
        assertEquals(Set.of(), notice.due(35_999));
        assertEquals(Set.of("d"), notice.due(36_000));

        notice.arrived(List.of("e"), 40_000);
        notice.clear();
        assertEquals(Set.of(), notice.due(100_000));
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
        assertEquals("3 new map art pictures (2 for sale here).", MapArtNotice.text(cache, hashes));

        // What the website shows already is left out
        cache.sent(hashes.get(1), shelf, true, 0);
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(hashes.get(1))), 0);
        assertEquals("2 new map art pictures (1 for sale here).", MapArtNotice.text(cache, hashes));
        assertNull(MapArtNotice.text(cache, List.of(hashes.get(3))));
    }

    @Test
    void saysHowManyAreNewAndHowManyToAdd() {
        assertEquals("6 new map art pictures (4 for sale here).", MapArtNotice.text(6, 4));
        assertEquals("1 new map art picture.", MapArtNotice.text(1, 0));
    }
}
