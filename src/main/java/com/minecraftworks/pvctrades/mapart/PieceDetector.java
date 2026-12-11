package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;

import org.jspecify.annotations.Nullable;

/**
 * Finds larger pictures on walls: item frames facing the same way on one plane whose maps continue each other across
 * their seams, at least two maps, at most {@link Piece#MAX_SIDE} across and down. Neighbours alone are not enough
 * (separate pictures hang edge to edge in shops): a seam joins when shapes and colours go on across it as they do
 * inside the maps ({@link MapEdges.Seam#strong()}). Otherwise only maps of one series join (both unnamed and made one
 * after the other, {@link #NEAR_IDS}, or named alike but for their place, {@link NameHints#series}), unless the seam
 * is clearly broken. A frame on a floor or ceiling turns its map with the frame's rotation in a way not modelled, so
 * a floor or ceiling is tried every way round (see {@link #floor}).
 */
public final class PieceDetector {
    /** Least maps in a larger picture. */
    static final int MIN_MAPS = 2;
    /** Unnamed maps whose ids are at most this far apart were made together: an unclear seam between them joins. */
    static final int NEAR_IDS = 256;
    /** Seams remembered, so a wall in view isn't compared again every second. */
    private static final int MAX_SEAMS = 4_096;

    private static final int QUARTER_TURNS = 4;
    /** Floors' layouts are compared by their seams to the hundredth. */
    private static final double PERCENT = 100;
    /** The map id of a picture no longer collected: it is near no other. */
    static final int UNKNOWN_ID = -1;

    /**
     * An item frame.
     *
     * @param x the frame's block
     * @param y the frame's block
     * @param z the frame's block
     * @param facing where it faces, away from its wall: {@code north}, {@code south}, {@code east}, {@code west},
     *     {@code up} or {@code down}
     * @param hash the picture of its locked map, {@code null} for no usable map (empty, another item, unlocked)
     * @param waiting it holds a map whose picture hasn't come yet: its wall waits for it
     * @param rotation the frame's rotation (0–7; a map turns a quarter for each step, so 4 is 0 again)
     * @param name its map's custom name, empty for none
     * @param mapId its map's id ({@link #UNKNOWN_ID} when not known)
     */
    public record Frame(
            int x,
            int y,
            int z,
            String facing,
            @Nullable String hash,
            boolean waiting,
            int rotation,
            String name,
            int mapId) {
        boolean hasMap() {
            return hash != null || waiting;
        }
    }

    /**
     * A larger picture found.
     *
     * @param x the top-left frame's block
     * @param y the top-left frame's block
     * @param z the top-left frame's block
     * @param name the name its maps carry most, empty for none
     */
    public record Found(Piece.Layout layout, String name, int x, int y, int z) {}

    /** A wall: frames facing one way on one plane, by their place across (to the right) and down. */
    private record Wall(String facing, int plane) {}

    private record Spot(int across, int down) {}

    private final IntUnaryOperator rgb;
    private final Function<String, byte @Nullable []> colors;
    private final Map<String, MapEdges.Seam> seams = new LinkedHashMap<>(MAX_SEAMS, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, MapEdges.Seam> eldest) {
            return size() > MAX_SEAMS;
        }
    };

    /**
     * @param rgb a colour index's colour, {@code 0xRRGGBB}: the game's map palette
     * @param colors a picture's 16,384 indices, {@code null} when unknown
     */
    public PieceDetector(IntUnaryOperator rgb, Function<String, byte @Nullable []> colors) {
        this.rgb = rgb;
        this.colors = colors;
    }

    /** The larger pictures among the frames, each wall's in the order of its frames, then the floors and ceilings. */
    public List<Found> find(List<Frame> frames) {
        Map<Wall, Map<Spot, Frame>> walls = new LinkedHashMap<>();
        Map<Wall, List<Frame>> floors = new LinkedHashMap<>();
        for (Frame frame : frames) {
            Wall wall = wall(frame);
            if (wall != null) {
                walls.computeIfAbsent(wall, key -> new LinkedHashMap<>()).putIfAbsent(spot(frame), frame);
            } else if (frame.facing().equals("up") || frame.facing().equals("down")) {
                floors.computeIfAbsent(new Wall(frame.facing(), frame.y()), key -> new ArrayList<>())
                        .add(frame);
            }
        }
        List<Found> found = new ArrayList<>();
        for (Map.Entry<Wall, Map<Spot, Frame>> wall : walls.entrySet()) {
            for (List<Spot> component : components(wall.getValue())) {
                Found piece = piece(wall.getValue(), component, spot -> block(wall.getKey(), spot));
                if (piece != null) {
                    found.add(piece);
                }
            }
        }
        for (Map.Entry<Wall, List<Frame>> floor : floors.entrySet()) {
            found.addAll(floor(floor.getKey().plane(), floor.getValue()));
        }
        return found;
    }

    /**
     * How a floor (or ceiling) is laid out: from above, x across and z down; which way is up for its picture, and
     * which way a frame's rotation turns a map there, is not known. So the grid is tried turned by each quarter with
     * every map's rotation along, the rotation counted either way: the way whose seams continue best wins, then the
     * one the maps' names agree with, then the plain one. (Turning the whole picture keeps its seams, so only names
     * can tell which side is its top.)
     */
    private record Layout(int sign, int turns, Map<Spot, Frame> grid, double continuity, int names) {}

    private List<Found> floor(int y, List<Frame> frames) {
        Layout best = null;
        for (int sign : new int[] {1, -1}) {
            for (int turns = 0; turns < QUARTER_TURNS; turns++) {
                Map<Spot, Frame> grid = new LinkedHashMap<>();
                for (Frame frame : frames) {
                    grid.putIfAbsent(
                            turn(new Spot(frame.x(), frame.z()), turns),
                            turned(frame, sign * frame.rotation() + turns));
                }
                Layout layout = new Layout(
                        sign, turns, grid, Math.round(meanContinuity(grid) * PERCENT) / PERCENT, nameAgreement(grid));
                if (best == null
                        || layout.continuity() > best.continuity()
                        || (layout.continuity() == best.continuity() && layout.names() > best.names())) {
                    best = layout;
                }
            }
        }
        List<Found> found = new ArrayList<>();
        if (best == null) {
            return found;
        }
        int back = Math.floorMod(-best.turns(), QUARTER_TURNS);
        for (List<Spot> component : components(best.grid())) {
            Found piece = piece(best.grid(), component, spot -> {
                Spot base = turn(spot, back);
                return new int[] {base.across(), y, base.down()};
            });
            if (piece != null) {
                found.add(piece);
            }
        }
        return found;
    }

    /** A place on a grid turned a number of quarters clockwise. */
    private static Spot turn(Spot spot, int turns) {
        Spot at = spot;
        for (int i = 0; i < turns; i++) {
            at = new Spot(-at.down(), at.across());
        }
        return at;
    }

    private static Frame turned(Frame frame, int rotation) {
        return new Frame(
                frame.x(),
                frame.y(),
                frame.z(),
                frame.facing(),
                frame.hash(),
                frame.waiting(),
                Math.floorMod(rotation, QUARTER_TURNS),
                frame.name(),
                frame.mapId());
    }

    /** How well a grid's neighbours continue each other: the mean share over its seams, -1 when none is known. */
    private double meanContinuity(Map<Spot, Frame> grid) {
        double sum = 0;
        int seen = 0;
        for (Map.Entry<Spot, Frame> entry : grid.entrySet()) {
            String first = entry.getValue().hash();
            for (boolean across : new boolean[] {true, false}) {
                Spot spot = entry.getKey();
                Frame next = grid.get(
                        across ? new Spot(spot.across() + 1, spot.down()) : new Spot(spot.across(), spot.down() + 1));
                String second = next == null ? null : next.hash();
                if (first == null || next == null || second == null) {
                    continue;
                }
                MapEdges.Seam seam = seam(first, entry.getValue().rotation(), second, next.rotation(), across);
                if (seam != null) {
                    sum += seam.continuity();
                    seen++;
                }
            }
        }
        return seen == 0 ? -1 : sum / seen;
    }

    /** How well a layout's neighbours continue each other: the mean share over its seams, -1 when none is known. */
    public double meanContinuity(Piece.Layout layout) {
        Map<Spot, Frame> grid = new LinkedHashMap<>();
        for (int i = 0; i < layout.cells().size(); i++) {
            Piece.Cell cell = layout.cells().get(i);
            if (cell != null) {
                grid.put(
                        new Spot(i % layout.width(), i / layout.width()),
                        new Frame(0, 0, 0, "south", cell.hash(), false, cell.rotation(), "", UNKNOWN_ID));
            }
        }
        return meanContinuity(grid);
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
    /**
     * Whether a larger picture's maps still hold together as one under the seam rules: a piece found by an earlier
     * version, or before its seams were looked at, may not.
     *
     * @param mapIds a picture's map id, {@code null} when unknown
     * @param names a picture's custom name, empty for none
     */
    public boolean holdsTogether(
            Piece.Layout layout, Function<String, @Nullable Integer> mapIds, Function<String, String> names) {
        Map<Spot, Frame> grid = new LinkedHashMap<>();
        for (int i = 0; i < layout.cells().size(); i++) {
            Piece.Cell cell = layout.cells().get(i);
            if (cell != null) {
                Integer id = mapIds.apply(cell.hash());
                grid.put(
                        new Spot(i % layout.width(), i / layout.width()),
                        new Frame(
                                0,
                                0,
                                0,
                                "south",
                                cell.hash(),
                                false,
                                cell.rotation(),
                                names.apply(cell.hash()),
                                id == null ? UNKNOWN_ID : id));
            }
        }
        List<List<Spot>> parts = components(grid);
        return parts.size() == 1 && parts.getFirst().size() == layout.maps();
    }

    /**
     * The frames with maps joined over their seams, each group in the order of its frames. A frame whose picture
     * hasn't come joins its neighbours, so their wall waits for it.
     */
    private List<List<Spot>> components(Map<Spot, Frame> frames) {
        Map<Spot, Spot> parent = new HashMap<>();
        for (Map.Entry<Spot, Frame> entry : frames.entrySet()) {
            if (entry.getValue().hasMap()) {
                parent.put(entry.getKey(), entry.getKey());
            }
        }
        for (Spot spot : List.copyOf(parent.keySet())) {
            Frame frame = frames.get(spot);
            for (boolean across : new boolean[] {true, false}) {
                Spot next =
                        across ? new Spot(spot.across() + 1, spot.down()) : new Spot(spot.across(), spot.down() + 1);
                Frame neighbour = frames.get(next);
                if (frame != null && neighbour != null && parent.containsKey(next) && joins(frame, neighbour, across)) {
                    parent.put(root(parent, spot), root(parent, next));
                }
            }
        }
        Map<Spot, List<Spot>> groups = new LinkedHashMap<>();
        for (Spot spot : frames.keySet()) {
            if (parent.containsKey(spot)) {
                groups.computeIfAbsent(root(parent, spot), key -> new ArrayList<>())
                        .add(spot);
            }
        }
        return new ArrayList<>(groups.values());
    }

    private static Spot root(Map<Spot, Spot> parent, Spot spot) {
        Spot at = spot;
        Spot up = parent.get(at);
        while (up != null && !up.equals(at)) {
            at = up;
            up = parent.get(at);
        }
        return at;
    }

    /**
     * Whether two neighbouring maps are one picture: a strong seam always joins; otherwise only maps of one series
     * join (named alike but for their place, or both unnamed and made one after the other), unless the seam is
     * clearly broken. Maps named differently, or a named one beside an unnamed one, need a strong seam.
     *
     * @param first the left (or upper) one
     * @param across side by side, else one over the other
     */
    boolean joins(Frame first, Frame second, boolean across) {
        String firstHash = first.hash();
        String secondHash = second.hash();
        if (firstHash == null || secondHash == null) {
            return first.waiting() || second.waiting();
        }
        MapEdges.Seam seam = seam(firstHash, first.rotation(), secondHash, second.rotation(), across);
        if (seam != null && seam.strong()) {
            return true;
        }
        if ((seam != null && seam.broken()) || !NameHints.sameSeries(first.name(), second.name())) {
            return false;
        }
        if (!first.name().isBlank()) {
            return true;
        }
        return first.mapId() != UNKNOWN_ID
                && second.mapId() != UNKNOWN_ID
                && Math.abs((long) first.mapId() - second.mapId()) <= NEAR_IDS;
    }

    private MapEdges.@Nullable Seam seam(
            String first, int firstRotation, String second, int secondRotation, boolean across) {
        String key = first + "/" + Math.floorMod(firstRotation, QUARTER_TURNS) + (across ? ">" : "v") + second + "/"
                + Math.floorMod(secondRotation, QUARTER_TURNS);
        MapEdges.Seam known = seams.get(key);
        if (known != null) {
            return known;
        }
        byte[] a = colors.apply(first);
        byte[] b = colors.apply(second);
        if (a == null || b == null || a.length != MapColors.SIZE || b.length != MapColors.SIZE) {
            return null;
        }
        MapEdges.Seam seam = MapEdges.seam(a, firstRotation, b, secondRotation, across, rgb);
        seams.put(key, seam);
        return seam;
    }

    private static @Nullable Found piece(Map<Spot, Frame> frames, List<Spot> component, Function<Spot, int[]> block) {
        int left = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int top = Integer.MAX_VALUE;
        int bottom = Integer.MIN_VALUE;
        for (Spot spot : component) {
            Frame frame = frames.get(spot);
            if (frame != null && frame.waiting()) {
                return null;
            }
            left = Math.min(left, spot.across());
            right = Math.max(right, spot.across());
            top = Math.min(top, spot.down());
            bottom = Math.max(bottom, spot.down());
        }
        int width = right - left + 1;
        int height = bottom - top + 1;
        if (component.size() < MIN_MAPS || width > Piece.MAX_SIDE || height > Piece.MAX_SIDE) {
            return null;
        }
        List<Piece.@Nullable Cell> cells = new ArrayList<>();
        Map<String, Integer> names = new LinkedHashMap<>();
        for (int down = top; down <= bottom; down++) {
            for (int across = left; across <= right; across++) {
                Spot spot = new Spot(across, down);
                Frame frame = component.contains(spot) ? frames.get(spot) : null;
                String hash = frame == null ? null : frame.hash();
                if (frame == null || hash == null) {
                    cells.add(null);
                    continue;
                }
                cells.add(new Piece.Cell(hash, Math.floorMod(frame.rotation(), QUARTER_TURNS)));
                // "Napoleon 1_0" and "Napoleon 0_0" are both "Napoleon"; "Top_left" names nothing
                NameHints.Hint hint = NameHints.of(frame.name());
                String name = hint == null ? frame.name().strip() : hint.base();
                if (!name.isEmpty()) {
                    names.merge(name, 1, Integer::sum);
                }
            }
        }
        int[] corner = block.apply(new Spot(left, top));
        return new Found(new Piece.Layout(width, height, cells), commonest(names), corner[0], corner[1], corner[2]);
    }
    /** The name most maps carry; the first of them on a tie. */
    private static String commonest(Map<String, Integer> names) {
        String best = "";
        int most = 0;
        for (Map.Entry<String, Integer> name : names.entrySet()) {
            if (name.getValue() > most) {
                best = name.getKey();
                most = name.getValue();
            }
        }
        return best;
    }

    /** The wall of a frame; {@code null} for a frame on a floor or ceiling. */
    private static @Nullable Wall wall(Frame frame) {
        return switch (frame.facing()) {
            case "north", "south" -> new Wall(frame.facing(), frame.z());
            case "east", "west" -> new Wall(frame.facing(), frame.x());
            default -> null;
        };
    }

    /**
     * A frame's place on its wall as seen by a player facing it: across grows to the right, down grows downwards.
     * The right of a player facing a wall is the facing's counter-clockwise turn (seen from above): a frame facing
     * north is looked at southwards, with west on the right.
     */
    private static Spot spot(Frame frame) {
        int across = switch (frame.facing()) {
            case "north" -> -frame.x();
            case "south" -> frame.x();
            case "east" -> -frame.z();
            default -> frame.z();
        };
        return new Spot(across, -frame.y());
    }

    /** The block at a place on a wall. */
    private static int[] block(Wall wall, Spot spot) {
        int y = -spot.down();
        return switch (wall.facing()) {
            case "north" -> new int[] {-spot.across(), y, wall.plane()};
            case "south" -> new int[] {spot.across(), y, wall.plane()};
            case "east" -> new int[] {wall.plane(), y, -spot.across()};
            default -> new int[] {wall.plane(), y, spot.across()};
        };
    }
}
