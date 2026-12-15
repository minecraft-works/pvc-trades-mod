package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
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
 * a floor or ceiling is tried every way round ({@link FloorLayout}). The stages: the frames' grids ({@link FrameGrid}),
 * the groups joined over their seams ({@link SeamJoiner}), each group as a picture ({@link PieceBuilder}).
 */
public final class PieceDetector {
    /** Least maps in a larger picture. */
    static final int MIN_MAPS = 2;
    /** Unnamed maps whose ids are at most this far apart were made together: an unclear seam between them joins. */
    static final int NEAR_IDS = 256;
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

    private final SeamJoiner seams;

    /**
     * @param rgb a colour index's colour, {@code 0xRRGGBB}: the game's map palette
     * @param colors a picture's 16,384 indices, {@code null} when unknown
     */
    public PieceDetector(IntUnaryOperator rgb, Function<String, byte @Nullable []> colors) {
        this.seams = new SeamJoiner(rgb, colors);
    }

    /**
     * Starts a run of work: until {@link #endRun}, at most {@link SeamJoiner#SEAMS_PER_RUN} seams new to it are worked
     * out, so a crowded new street doesn't make one tick long. Without a run, every seam is.
     */
    public void startRun() {
        seams.startRun();
    }

    /**
     * Ends a run: whether its work had every seam it needed. When not, its result is to be thrown away and the work
     * done again later; the seams worked out are remembered, and after a few such runs one works them all out.
     */
    public boolean endRun() {
        return seams.endRun();
    }

    /** The larger pictures among the frames, each wall's in the order of its frames, then the floors and ceilings. */
    public List<Found> find(List<Frame> frames) {
        Map<FrameGrid.Wall, Map<FrameGrid.Spot, Frame>> walls = new LinkedHashMap<>();
        Map<FrameGrid.Wall, List<Frame>> floors = new LinkedHashMap<>();
        for (Frame frame : frames) {
            FrameGrid.Wall wall = FrameGrid.wall(frame);
            if (wall != null) {
                walls.computeIfAbsent(wall, key -> new LinkedHashMap<>()).putIfAbsent(FrameGrid.spot(frame), frame);
            } else if (frame.facing().equals("up") || frame.facing().equals("down")) {
                floors.computeIfAbsent(new FrameGrid.Wall(frame.facing(), frame.y()), key -> new ArrayList<>())
                        .add(frame);
            }
        }
        List<Found> found = new ArrayList<>();
        for (Map.Entry<FrameGrid.Wall, Map<FrameGrid.Spot, Frame>> wall : walls.entrySet()) {
            pieces(wall.getValue(), spot -> FrameGrid.block(wall.getKey(), spot), found);
        }
        for (Map.Entry<FrameGrid.Wall, List<Frame>> floor : floors.entrySet()) {
            FloorLayout best = FloorLayout.best(floor.getValue(), seams);
            if (best != null) {
                int y = floor.getKey().plane();
                pieces(best.grid(), spot -> best.block(spot, y), found);
            }
        }
        return found;
    }

    private void pieces(Map<FrameGrid.Spot, Frame> grid, Function<FrameGrid.Spot, int[]> block, List<Found> found) {
        for (List<FrameGrid.Spot> component : seams.components(grid)) {
            Found piece = PieceBuilder.piece(grid, component, block);
            if (piece != null) {
                found.add(piece);
            }
        }
    }

    /** How well a layout's neighbours continue each other: the mean share over its seams, -1 when none is known. */
    public double meanContinuity(Piece.Layout layout) {
        return seams.meanContinuity(FrameGrid.grid(
                layout, cell -> new Frame(0, 0, 0, "south", cell.hash(), false, cell.rotation(), "", UNKNOWN_ID)));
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
        Map<FrameGrid.Spot, Frame> grid = FrameGrid.grid(layout, cell -> {
            Integer id = mapIds.apply(cell.hash());
            return new Frame(
                    0,
                    0,
                    0,
                    "south",
                    cell.hash(),
                    false,
                    cell.rotation(),
                    names.apply(cell.hash()),
                    id == null ? UNKNOWN_ID : id);
        });
        List<List<FrameGrid.Spot>> parts = seams.components(grid);
        return parts.size() == 1 && parts.getFirst().size() == layout.maps();
    }
}
