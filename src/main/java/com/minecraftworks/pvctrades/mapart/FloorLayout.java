package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.mapart.FrameGrid.Spot;
import com.minecraftworks.pvctrades.mapart.PieceDetector.Frame;

/**
 * How a floor (or ceiling) is laid out: from above, x across and z down; which way is up for its picture, and which
 * way a frame's rotation turns a map there, is not known. So the grid is tried turned by each quarter with every map's
 * rotation along, the rotation counted either way: the way whose seams continue best wins, then the one the maps'
 * names agree with, then the plain one. (Turning the whole picture keeps its seams, so only names can tell which side
 * is its top.)
 *
 * @param turns the quarter turns clockwise from the blocks to the grid
 */
record FloorLayout(int turns, Map<Spot, Frame> grid, double continuity, int names) {
    /** Floors' layouts are compared by their seams to the hundredth. */
    private static final double PERCENT = 100;

    /** The best layout of a floor's frames; {@code null} for none. */
    static @Nullable FloorLayout best(List<Frame> frames, SeamJoiner seams) {
        FloorLayout best = null;
        for (int sign : new int[] {1, -1}) {
            for (int turns = 0; turns < FrameGrid.QUARTER_TURNS; turns++) {
                Map<Spot, Frame> grid = new LinkedHashMap<>();
                for (Frame frame : frames) {
                    grid.putIfAbsent(
                            FrameGrid.turn(new Spot(frame.x(), frame.z()), turns),
                            FrameGrid.turned(frame, sign * frame.rotation() + turns));
                }
                FloorLayout layout = new FloorLayout(
                        turns, grid, Math.round(seams.meanContinuity(grid) * PERCENT) / PERCENT, nameAgreement(grid));
                if (best == null
                        || layout.continuity() > best.continuity()
                        || (layout.continuity() == best.continuity() && layout.names() > best.names())) {
                    best = layout;
                }
            }
        }
        return best;
    }

    /** The block of a place on this layout's grid, at the floor's height. */
    int[] block(Spot spot, int y) {
        Spot base = FrameGrid.turn(spot, Math.floorMod(-turns, FrameGrid.QUARTER_TURNS));
        return new int[] {base.across(), y, base.down()};
    }

    /**
     * How far the maps' names agree with their places on a grid: for each two maps whose names place them
     * ({@link NameHints}, the same base), one for each direction they agree on, less one for each they contradict.
     */
    private static int nameAgreement(Map<Spot, Frame> grid) {
        List<Map.Entry<Spot, NameHints.Hint>> named = new ArrayList<>();
        for (Map.Entry<Spot, Frame> entry : grid.entrySet()) {
            NameHints.Hint hint = NameHints.of(entry.getValue().name());
            if (hint != null) {
                named.add(Map.entry(entry.getKey(), hint));
            }
        }
        int agreement = 0;
        for (int i = 0; i < named.size(); i++) {
            for (int j = i + 1; j < named.size(); j++) {
                NameHints.Hint first = named.get(i).getValue();
                NameHints.Hint second = named.get(j).getValue();
                if (!first.group().equals(second.group())) {
                    continue;
                }
                Spot a = named.get(i).getKey();
                Spot b = named.get(j).getKey();
                agreement += agree(first.column() - second.column(), a.across() - b.across());
                agreement += agree(first.row() - second.row(), a.down() - b.down());
            }
        }
        return agreement;
    }

    private static int agree(int named, int placed) {
        return named == 0 || placed == 0 ? 0 : Integer.signum(named) == Integer.signum(placed) ? 1 : -1;
    }
}
