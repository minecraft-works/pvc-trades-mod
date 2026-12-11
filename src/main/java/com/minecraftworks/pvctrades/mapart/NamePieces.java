package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;

import org.jspecify.annotations.Nullable;

/**
 * Larger pictures by their maps' names ({@link NameHints}), for maps never seen hanging together: bought, carried,
 * or kept apart. Maps whose names share a base and say distinct places make one, each map unturned, a place nobody
 * names an empty cell. Maps named only by their place ("Top_left", "Mid_right") share no base: those hanging next to
 * each other make one. Two numbers are taken as column then row, unless the pictures continue each other better the
 * other way round.
 */
public final class NamePieces {
    /** A layout read the other way round must continue this much better (mean share of matching pixels) to win. */
    static final double TRANSPOSE_MARGIN = 0.1;

    private static final int GRID_SIDE = 3;
    private static final int MIDDLE = 1;

    private NamePieces() {}

    /**
     * A larger picture by names.
     *
     * @param name the maps' base name, as the first of them writes it
     * @param topLeft the picture of the first map, row by row from the top left
     * @param decisive every place of its grid named, and laid out as named (not read the other way round): the names
     *     say all of its layout, so it wins over a wall of the same maps that disagrees
     */
    public record Found(Piece.Layout layout, String name, String topLeft, boolean decisive) {}

    /** The larger pictures the pictures' names make. */
    public static List<Found> find(Collection<Picture> pictures, PieceDetector seams) {
        Map<String, List<Placed>> groups = new LinkedHashMap<>();
        Map<NameHints.Scheme, List<Placed>> placesOnly = new LinkedHashMap<>();
        for (Picture picture : pictures) {
            NameHints.Hint hint = NameHints.of(picture.name());
            if (hint == null) {
                continue;
            }
            Placed placed = new Placed(picture.hash(), hint, picture.seen());
            if (!hint.base().isEmpty()) {
                groups.computeIfAbsent(hint.group(), key -> new ArrayList<>()).add(placed);
            } else if (picture.seen().kind() == Picture.Kind.FRAME) {
                placesOnly
                        .computeIfAbsent(hint.scheme(), key -> new ArrayList<>())
                        .add(placed);
            }
        }
        List<List<Placed>> all = new ArrayList<>(groups.values());
        for (List<Placed> named : placesOnly.values()) {
            all.addAll(neighbours(named));
        }
        List<Found> found = new ArrayList<>();
        for (List<Placed> group : all) {
            Found piece = piece(group, seams);
            if (piece != null) {
                found.add(piece);
            }
        }
        return found;
    }

    private record Placed(String hash, NameHints.Hint hint, Picture.Seen seen) {}

    /** The maps hanging next to each other (also corner to corner), in one world. */
    private static List<List<Placed>> neighbours(List<Placed> maps) {
        int[] parent = new int[maps.size()];
        for (int i = 0; i < parent.length; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < maps.size(); i++) {
            for (int j = i + 1; j < maps.size(); j++) {
                if (touch(maps.get(i).seen(), maps.get(j).seen())) {
                    parent[root(parent, i)] = root(parent, j);
                }
            }
        }
        Map<Integer, List<Placed>> groups = new LinkedHashMap<>();
        for (int i = 0; i < maps.size(); i++) {
            groups.computeIfAbsent(root(parent, i), key -> new ArrayList<>()).add(maps.get(i));
        }
        return new ArrayList<>(groups.values());
    }

    private static boolean touch(Picture.Seen a, Picture.Seen b) {
        return a.world().equals(b.world())
                && Math.abs(a.x() - b.x()) <= 1
                && Math.abs(a.y() - b.y()) <= 1
                && Math.abs(a.z() - b.z()) <= 1;
    }

    private static int root(int[] parent, int i) {
        int at = i;
        while (parent[at] != at) {
            at = parent[at];
        }
        return at;
    }

    private static @Nullable Found piece(List<Placed> group, PieceDetector seams) {
        NameHints.Scheme scheme = group.getFirst().hint().scheme();
        NavigableSet<Integer> columns = new TreeSet<>();
        NavigableSet<Integer> rows = new TreeSet<>();
        for (Placed placed : group) {
            columns.add(placed.hint().column());
            rows.add(placed.hint().row());
        }
        Map<List<Integer>, String> cells = new LinkedHashMap<>();
        for (Placed placed : group) {
            int column = place(scheme, columns, placed.hint().column());
            int row = place(scheme, rows, placed.hint().row());
            String known = cells.putIfAbsent(List.of(column, row), placed.hash());
            if (known != null && !known.equals(placed.hash())) {
                // Two pictures say the same place: which is which is unknown
                return null;
            }
        }
        if (cells.size() < PieceDetector.MIN_MAPS) {
            return null;
        }
        Piece.Layout layout = scheme == NameHints.Scheme.GRID
                ? layout(cells, false, side(columns), side(rows))
                : layout(cells, false, 0, 0);
        if (layout == null) {
            return null;
        }
        boolean asNamed = true;
        if (scheme == NameHints.Scheme.NUMBERS) {
            Piece.Layout transposed = layout(cells, true, 0, 0);
            if (transposed != null
                    && seams.meanContinuity(transposed) > seams.meanContinuity(layout) + TRANSPOSE_MARGIN) {
                layout = transposed;
                asNamed = false;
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
                : new Found(
                        layout,
                        group.getFirst().hint().base(),
                        topLeft,
                        asNamed && layout.maps() == layout.cells().size());
    }

    /**
     * A map's column (or row) in its layout. Numbers count from the least named. Corner names: one column when all
     * name the same, three when one is in the middle, else two (left and right).
     */
    private static int place(NameHints.Scheme scheme, NavigableSet<Integer> used, int named) {
        if (scheme != NameHints.Scheme.GRID) {
            return named - used.first();
        }
        if (used.size() == 1) {
            return 0;
        }
        return used.contains(MIDDLE) ? named : named / 2;
    }

    private static int side(Set<Integer> used) {
        if (used.size() == 1) {
            return 1;
        }
        return used.contains(MIDDLE) ? GRID_SIDE : 2;
    }

    /**
     * The cells as a layout.
     *
     * @param transposed the numbers read as row then column
     * @param width for corner names, the columns; 0 to fit the cells
     * @param height for corner names, the rows; 0 to fit the cells
     */
    private static Piece.@Nullable Layout layout(
            Map<List<Integer>, String> cells, boolean transposed, int width, int height) {
        int across = width;
        int down = height;
        for (List<Integer> place : cells.keySet()) {
            across = Math.max(across, (transposed ? place.get(1) : place.get(0)) + 1);
            down = Math.max(down, (transposed ? place.get(0) : place.get(1)) + 1);
        }
        if (across > Piece.MAX_SIDE || down > Piece.MAX_SIDE) {
            return null;
        }
        List<Piece.@Nullable Cell> grid = new ArrayList<>();
        for (int i = 0; i < across * down; i++) {
            grid.add(null);
        }
        for (Map.Entry<List<Integer>, String> cell : cells.entrySet()) {
            int column = transposed ? cell.getKey().get(1) : cell.getKey().get(0);
            int row = transposed ? cell.getKey().get(0) : cell.getKey().get(1);
            grid.set(row * across + column, new Piece.Cell(cell.getValue(), 0));
        }
        return new Piece.Layout(across, down, grid);
    }
}
