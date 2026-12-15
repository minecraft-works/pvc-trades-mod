package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.mapart.FrameGrid.Spot;
import com.minecraftworks.pvctrades.mapart.PieceDetector.Frame;

/**
 * Which neighbouring maps on a grid are one picture, by their seams ({@link MapEdges.Seam}), names and map ids; the
 * seams are remembered, so a wall in view isn't compared again every second.
 */
final class SeamJoiner {
    /** Seams remembered. */
    private static final int MAX_SEAMS = 4_096;
    /**
     * Seams worked out in one run at most (a new wall's took up to 10 ms in a tick): the rest wait for the next run,
     * which finds these remembered. A run that had to leave seams out is not complete ({@link #endRun}).
     */
    static final int SEAMS_PER_RUN = 32;
    /** After this many runs in a row that left seams out, one works them all out: a wall of more than are kept. */
    static final int LIMITED_RUNS = 8;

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
    SeamJoiner(IntUnaryOperator rgb, Function<String, byte @Nullable []> colors) {
        this.rgb = rgb;
        this.colors = colors;
    }

    /** Whether a run is on its way: only then are the seams worked out limited. */
    private boolean running;

    private int workedOut;
    private boolean leftOut;
    /** The runs in a row that left seams out. */
    private int limitedRuns;

    /** Starts a run: at most {@link #SEAMS_PER_RUN} seams are worked out until {@link #endRun}. */
    void startRun() {
        running = true;
        workedOut = 0;
        leftOut = false;
    }

    /** Ends a run: whether it worked out every seam it needed (its result holds). */
    boolean endRun() {
        running = false;
        limitedRuns = leftOut ? limitedRuns + 1 : 0;
        return !leftOut;
    }

    /**
     * The frames with maps joined over their seams, each group in the order of its frames. A frame whose picture
     * hasn't come joins its neighbours, so their wall waits for it.
     */
    List<List<Spot>> components(Map<Spot, Frame> frames) {
        Map<Spot, Spot> parent = new HashMap<>();
        for (Map.Entry<Spot, Frame> entry : frames.entrySet()) {
            if (entry.getValue().hasMap()) {
                parent.put(entry.getKey(), entry.getKey());
            }
        }
        for (Spot spot : List.copyOf(parent.keySet())) {
            Frame frame = frames.get(spot);
            for (boolean across : new boolean[] {true, false}) {
                Spot next = spot.next(across);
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
        return first.mapId() != PieceDetector.UNKNOWN_ID
                && second.mapId() != PieceDetector.UNKNOWN_ID
                && Math.abs((long) first.mapId() - second.mapId()) <= PieceDetector.NEAR_IDS;
    }

    /** How well a grid's neighbours continue each other: the mean share over its seams, -1 when none is known. */
    double meanContinuity(Map<Spot, Frame> grid) {
        double sum = 0;
        int seen = 0;
        for (Map.Entry<Spot, Frame> entry : grid.entrySet()) {
            String first = entry.getValue().hash();
            for (boolean across : new boolean[] {true, false}) {
                Frame next = grid.get(entry.getKey().next(across));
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

    private MapEdges.@Nullable Seam seam(
            String first, int firstRotation, String second, int secondRotation, boolean across) {
        String key = first + "/" + Math.floorMod(firstRotation, FrameGrid.QUARTER_TURNS) + (across ? ">" : "v") + second
                + "/" + Math.floorMod(secondRotation, FrameGrid.QUARTER_TURNS);
        MapEdges.Seam known = seams.get(key);
        if (known != null) {
            return known;
        }
        byte[] a = colors.apply(first);
        byte[] b = colors.apply(second);
        if (a == null || b == null || a.length != MapColors.SIZE || b.length != MapColors.SIZE) {
            return null;
        }
        if (running && workedOut >= SEAMS_PER_RUN && limitedRuns < LIMITED_RUNS) {
            leftOut = true;
            return null;
        }
        workedOut++;
        MapEdges.Seam seam = MapEdges.seam(a, firstRotation, b, secondRotation, across, rgb);
        seams.put(key, seam);
        return seam;
    }
}
