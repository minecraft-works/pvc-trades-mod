package com.minecraftworks.pvctrades.marker;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class LabelGroupsTest {
    private static LabelGroups.Box box(double left, double top) {
        return new LabelGroups.Box(left, top, left + 40, top + 9);
    }

    @Test
    void overlappingLabelsJoinTheFirstTheyOverlapAndApartTheyStayAlone() {
        List<LabelGroups.Group> groups = LabelGroups.of(
                List.of(box(100, 100), box(120, 104), box(300, 100), box(110, 95), box(100, 200), box(320, 108)));

        assertEquals(
                List.of(new LabelGroups.Group(0, 3), new LabelGroups.Group(2, 2), new LabelGroups.Group(4, 1)), groups);
    }

    @Test
    void labelsThatOnlyTouchStayApart() {
        assertEquals(
                List.of(new LabelGroups.Group(0, 1), new LabelGroups.Group(1, 1)),
                LabelGroups.of(List.of(box(0, 0), box(40, 0))));
    }

    @Test
    void noLabelsNoGroups() {
        assertEquals(List.of(), LabelGroups.of(List.of()));
    }

    @Test
    void theGroupAimedAtIsTheNearestWithinReach() {
        List<LabelGroups.Box> boxes = List.of(box(100, 100), box(300, 100), box(180, 100));
        List<LabelGroups.Group> groups = LabelGroups.of(boxes);

        // Inside a box, its group; between two, the nearer; too far from all, none
        assertEquals(1, LabelGroups.aimedAt(boxes, groups, 310, 104, 30));
        assertEquals(2, LabelGroups.aimedAt(boxes, groups, 170, 104, 30));
        assertEquals(-1, LabelGroups.aimedAt(boxes, groups, 200, 300, 30));
        assertEquals(-1, LabelGroups.aimedAt(boxes, List.of(), 100, 100, 30));
    }
}
