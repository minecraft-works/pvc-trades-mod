package com.minecraftworks.pvctrades.mapart;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.mapart.PieceDetector.Frame;

/**
 * Where frames are on their walls, floors and ceilings: the grids the {@link PieceDetector} looks for larger pictures
 * on, and the way back from a grid to the blocks.
 */
final class FrameGrid {
    static final int QUARTER_TURNS = 4;

    /** A wall: frames facing one way on one plane, by their place across (to the right) and down. */
    record Wall(String facing, int plane) {}

    /** A place on a grid: across grows to the right, down grows downwards. */
    record Spot(int across, int down) {
        /** The neighbour to the right, or the one below. */
        Spot next(boolean across) {
            return across ? new Spot(this.across + 1, down) : new Spot(this.across, down + 1);
        }
    }

    private FrameGrid() {}

    /** The wall of a frame; {@code null} for a frame on a floor or ceiling. */
    static @Nullable Wall wall(Frame frame) {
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
    static Spot spot(Frame frame) {
        int across = switch (frame.facing()) {
            case "north" -> -frame.x();
            case "south" -> frame.x();
            case "east" -> -frame.z();
            default -> frame.z();
        };
        return new Spot(across, -frame.y());
    }

    /** The block at a place on a wall. */
    static int[] block(Wall wall, Spot spot) {
        int y = -spot.down();
        return switch (wall.facing()) {
            case "north" -> new int[] {-spot.across(), y, wall.plane()};
            case "south" -> new int[] {spot.across(), y, wall.plane()};
            case "east" -> new int[] {wall.plane(), y, -spot.across()};
            default -> new int[] {wall.plane(), y, spot.across()};
        };
    }

    /** A place on a grid turned a number of quarters clockwise. */
    static Spot turn(Spot spot, int turns) {
        Spot at = spot;
        for (int i = 0; i < turns; i++) {
            at = new Spot(-at.down(), at.across());
        }
        return at;
    }

    /** A frame with its map turned to a rotation (quarter turns, any sign). */
    static Frame turned(Frame frame, int rotation) {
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

    /** A larger picture's maps on a grid, each as a frame made from its cell. */
    static Map<Spot, Frame> grid(Piece.Layout layout, Function<Piece.Cell, Frame> frame) {
        Map<Spot, Frame> grid = new LinkedHashMap<>();
        for (int i = 0; i < layout.cells().size(); i++) {
            Piece.Cell cell = layout.cells().get(i);
            if (cell != null) {
                grid.put(new Spot(i % layout.width(), i / layout.width()), frame.apply(cell));
            }
        }
        return grid;
    }
}
