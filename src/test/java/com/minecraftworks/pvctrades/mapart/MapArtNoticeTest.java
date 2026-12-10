package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class MapArtNoticeTest {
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
    void saysHowManyAreNewAndHowManyToAdd() {
        assertEquals("6 new map art pictures, 4 for sale here and not on the website yet.", MapArtNotice.text(6, 4));
        assertEquals("1 new map art picture.", MapArtNotice.text(1, 0));
        assertEquals("2 new map art pictures, 2 for sale here and not on the website yet.", MapArtNotice.text(2, 2));
    }
}
