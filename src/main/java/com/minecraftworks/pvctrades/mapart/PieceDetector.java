package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;

/**
 * Finds larger pictures on walls: item frames facing the same way on one plane whose maps touch side by side
 * (4-connected), at least two maps, at most {@link Piece#MAX_SIDE} across and down. Only walls: a frame on a floor
 * or ceiling turns its map with the frame's own rotation and the wall it hangs on, which this does not model.
 */
public final class PieceDetector {
    /** Least maps in a larger picture. */
    static final int MIN_MAPS = 2;

    private static final int QUARTER_TURNS = 4;

    private PieceDetector() {}

    /**
     * An item frame the client sees.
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
     */
    public record Frame(
            int x, int y, int z, String facing, @Nullable String hash, boolean waiting, int rotation, String name) {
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

    /** The larger pictures among the frames, each wall's in the order of its frames. */
    public static List<Found> find(List<Frame> frames) {
        Map<Wall, Map<Spot, Frame>> walls = new LinkedHashMap<>();
        for (Frame frame : frames) {
            Wall wall = wall(frame);
            if (wall != null) {
                walls.computeIfAbsent(wall, key -> new LinkedHashMap<>()).putIfAbsent(spot(frame), frame);
            }
        }
        List<Found> found = new ArrayList<>();
        for (Map.Entry<Wall, Map<Spot, Frame>> wall : walls.entrySet()) {
            Set<Spot> done = new HashSet<>();
            for (Map.Entry<Spot, Frame> start : wall.getValue().entrySet()) {
                if (!start.getValue().hasMap() || done.contains(start.getKey())) {
                    continue;
                }
                Set<Spot> component = component(wall.getValue(), start.getKey());
                done.addAll(component);
                Found piece = piece(wall.getKey(), wall.getValue(), component);
                if (piece != null) {
                    found.add(piece);
                }
            }
        }
        return found;
    }

    /** The frames with maps that touch the one at {@code start}, side by side. */
    private static Set<Spot> component(Map<Spot, Frame> frames, Spot start) {
        Set<Spot> component = new HashSet<>();
        Deque<Spot> next = new ArrayDeque<>();
        next.add(start);
        component.add(start);
        while (!next.isEmpty()) {
            Spot spot = next.poll();
            for (Spot side : List.of(
                    new Spot(spot.across() + 1, spot.down()),
                    new Spot(spot.across() - 1, spot.down()),
                    new Spot(spot.across(), spot.down() + 1),
                    new Spot(spot.across(), spot.down() - 1))) {
                Frame frame = frames.get(side);
                if (frame != null && frame.hasMap() && component.add(side)) {
                    next.add(side);
                }
            }
        }
        return component;
    }

    private static @Nullable Found piece(Wall wall, Map<Spot, Frame> frames, Set<Spot> component) {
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
                if (!frame.name().isBlank()) {
                    names.merge(frame.name().strip(), 1, Integer::sum);
                }
            }
        }
        int[] corner = block(wall, new Spot(left, top));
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
