package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * Larger pictures by their maps' names ({@link NameHints}), for maps never seen hanging together: bought, carried,
 * or kept apart. Maps whose names share a base and say distinct places make one, each map unturned, a place nobody
 * names an empty cell. Two numbers are taken as column then row, unless the pictures continue each other better the
 * other way round.
 */
public final class NamePieces {
    /** A layout read the other way round must continue this much better (mean share of matching pixels) to win. */
    static final double TRANSPOSE_MARGIN = 0.1;

    private static final int GRID_SIDE = 3;

    private NamePieces() {}

    /**
     * A larger picture by names.
     *
     * @param name the maps' base name, as the first of them writes it
     * @param topLeft the picture of the first map, row by row from the top left
     */
    public record Found(Piece.Layout layout, String name, String topLeft) {}

    /** The larger pictures the pictures' names make. */
    public static List<Found> find(Collection<Picture> pictures, PieceDetector seams) {
        Map<String, List<Placed>> groups = new LinkedHashMap<>();
        for (Picture picture : pictures) {
            NameHints.Hint hint = NameHints.of(picture.name());
            if (hint != null) {
                groups.computeIfAbsent(hint.group(), key -> new ArrayList<>()).add(new Placed(picture.hash(), hint));
            }
        }
        List<Found> found = new ArrayList<>();
        for (List<Placed> group : groups.values()) {
            Found piece = piece(group, seams);
            if (piece != null) {
                found.add(piece);
            }
        }
        return found;
    }

    private record Placed(String hash, NameHints.Hint hint) {}

    private static @Nullable Found piece(List<Placed> group, PieceDetector seams) {
        NameHints.Scheme scheme = group.getFirst().hint().scheme();
        boolean third = false;
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        for (Placed placed : group) {
            third |= scheme == NameHints.Scheme.GRID
                    && (placed.hint().column() == 1 || placed.hint().row() == 1);
            left = Math.min(left, placed.hint().column());
            top = Math.min(top, placed.hint().row());
        }
        Map<List<Integer>, String> cells = new LinkedHashMap<>();
        for (Placed placed : group) {
            int column = placed.hint().column();
            int row = placed.hint().row();
            if (scheme == NameHints.Scheme.GRID) {
                // Two by two when nothing is in the middle: right and bottom are the second column and row
                column = third ? column : column / 2;
                row = third ? row : row / 2;
            } else {
                column -= left;
                row -= top;
            }
            String known = cells.putIfAbsent(List.of(column, row), placed.hash());
            if (known != null && !known.equals(placed.hash())) {
                // Two pictures say the same place: which is which is unknown
                return null;
            }
        }
        if (cells.size() < PieceDetector.MIN_MAPS) {
            return null;
        }
        Piece.Layout layout = layout(cells, false, scheme == NameHints.Scheme.GRID ? GRID_SIDE : 0, third);
        if (layout == null) {
            return null;
        }
        if (scheme == NameHints.Scheme.NUMBERS) {
            Piece.Layout transposed = layout(cells, true, 0, false);
            if (transposed != null
                    && seams.meanContinuity(transposed) > seams.meanContinuity(layout) + TRANSPOSE_MARGIN) {
                layout = transposed;
            }
        }
        String topLeft = null;
        for (Piece.Cell cell : layout.cells()) {
            if (cell != null) {
                topLeft = cell.hash();
                break;
            }
        }
        return topLeft == null
                ? null
                : new Found(layout, group.getFirst().hint().base(), topLeft);
    }

    /**
     * The cells as a layout.
     *
     * @param transposed the numbers read as row then column
     * @param gridSide for corner names, 3 when a middle is named, else the layout fits the cells
     */
    private static Piece.@Nullable Layout layout(
            Map<List<Integer>, String> cells, boolean transposed, int gridSide, boolean third) {
        int width = 0;
        int height = 0;
        for (List<Integer> place : cells.keySet()) {
            width = Math.max(width, (transposed ? place.get(1) : place.get(0)) + 1);
            height = Math.max(height, (transposed ? place.get(0) : place.get(1)) + 1);
        }
        if (gridSide > 0) {
            width = third ? gridSide : 2;
            height = third ? gridSide : 2;
        }
        if (width > Piece.MAX_SIDE || height > Piece.MAX_SIDE) {
            return null;
        }
        List<Piece.@Nullable Cell> grid = new ArrayList<>();
        for (int i = 0; i < width * height; i++) {
            grid.add(null);
        }
        for (Map.Entry<List<Integer>, String> cell : cells.entrySet()) {
            int column = transposed ? cell.getKey().get(1) : cell.getKey().get(0);
            int row = transposed ? cell.getKey().get(0) : cell.getKey().get(1);
            grid.set(row * width + column, new Piece.Cell(cell.getValue(), 0));
        }
        return new Piece.Layout(width, height, grid);
    }
}
