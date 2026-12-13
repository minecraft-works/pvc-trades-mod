package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.mapart.FrameGrid.Spot;
import com.minecraftworks.pvctrades.mapart.PieceDetector.Found;
import com.minecraftworks.pvctrades.mapart.PieceDetector.Frame;

/** A group of joined frames as a larger picture: its layout, the name its maps carry most, its top-left block. */
final class PieceBuilder {
    private PieceBuilder() {}

    /**
     * The larger picture of a group of frames; {@code null} while one of them waits for its picture, or when it is too
     * small or too large.
     *
     * @param block the block of a place on the grid
     */
    static @Nullable Found piece(Map<Spot, Frame> frames, List<Spot> component, Function<Spot, int[]> block) {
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
        if (component.size() < PieceDetector.MIN_MAPS || width > Piece.MAX_SIDE || height > Piece.MAX_SIDE) {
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
                cells.add(new Piece.Cell(hash, Math.floorMod(frame.rotation(), FrameGrid.QUARTER_TURNS)));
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
}
