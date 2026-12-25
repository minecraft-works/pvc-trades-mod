package com.minecraftworks.pvctrades.marker;

import java.util.ArrayList;
import java.util.List;

/**
 * Markers whose labels overlap on the screen, grouped so they stay readable: each label joins the first earlier label
 * it overlaps (its group's leader, drawn with a count of the others); one overlapping none leads a group of its own.
 * Give the labels nearest first, so the nearest place leads.
 */
public final class LabelGroups {
    /**
     * A label's rectangle on the screen.
     *
     * @param left left edge
     * @param top top edge
     * @param right right edge
     * @param bottom bottom edge
     */
    public record Box(double left, double top, double right, double bottom) {
        boolean overlaps(Box other) {
            return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
        }
    }

    /**
     * A group: its leader, and how many labels it stands for (itself included).
     *
     * @param leader the index of the leading label
     * @param size how many labels the group has
     */
    public record Group(int leader, int size) {}

    private LabelGroups() {}

    /** The groups of labels, in the order of their leaders. */
    public static List<Group> of(List<Box> boxes) {
        List<Integer> leaders = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            Box box = boxes.get(i);
            int joined = -1;
            for (int g = 0; g < leaders.size() && joined < 0; g++) {
                if (boxes.get(leaders.get(g)).overlaps(box)) {
                    joined = g;
                }
            }
            if (joined < 0) {
                leaders.add(i);
                sizes.add(1);
            } else {
                sizes.set(joined, sizes.get(joined) + 1);
            }
        }
        List<Group> groups = new ArrayList<>();
        for (int g = 0; g < leaders.size(); g++) {
            groups.add(new Group(leaders.get(g), sizes.get(g)));
        }
        return groups;
    }
}
