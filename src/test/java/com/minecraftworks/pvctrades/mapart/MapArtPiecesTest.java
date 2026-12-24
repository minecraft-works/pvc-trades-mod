package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;

/** The larger pictures kept as they come ({@link MapArtPieces}) against the full scan of all pairs they replace. */
class MapArtPiecesTest {
    private static final List<String> POOL = List.of("a", "b", "c", "d", "e", "f");
    private static final int[] PLACES = {0, 10, 40, 100};

    /** The scan of all pairs after every new piece, with the layouts' pictures and map counts worked out each time. */
    private static final class FullScan {
        final Map<String, Piece> pieces = new LinkedHashMap<>();

        boolean see(Piece piece) {
            if (pieces.containsKey(piece.key())) {
                return false;
            }
            return keep(piece);
        }

        boolean seeNamePiece(Piece piece, boolean decisive) {
            if (pieces.containsKey(piece.key())) {
                return false;
            }
            for (Piece known : pieces.values()) {
                boolean beaten = decisive
                        && known.source() == Piece.Source.FRAME
                        && !sameArrangement(known.layout(), piece.layout());
                if (known.layout().hashes().equals(piece.layout().hashes()) && !beaten) {
                    return false;
                }
            }
            return keep(piece);
        }

        private boolean keep(Piece piece) {
            pieces.put(piece.key(), piece);
            List<Piece> parts =
                    pieces.values().stream().filter(this::isSubPiece).toList();
            parts.forEach(part -> pieces.remove(part.key()));
            return pieces.containsKey(piece.key());
        }

        boolean isSubPiece(Piece piece) {
            for (Piece other : pieces.values()) {
                if (other == piece) {
                    continue;
                }
                int maps = piece.layout().maps();
                int otherMaps = other.layout().maps();
                if (other.layout().hashes().containsAll(piece.layout().hashes())
                        && overlaps(piece, other)
                        && (otherMaps > maps || (otherMaps == maps && beats(other, piece)))) {
                    return true;
                }
            }
            return false;
        }

        private static boolean beats(Piece winner, Piece loser) {
            if (winner.source() == loser.source()) {
                return false;
            }
            Piece named = winner.source() == Piece.Source.NAME ? winner : loser;
            boolean namesWin = named.namesDecide() && !sameArrangement(winner.layout(), loser.layout());
            return namesWin == (winner == named);
        }

        private static boolean sameArrangement(Piece.Layout first, Piece.Layout second) {
            if (first.width() != second.width() || first.height() != second.height()) {
                return false;
            }
            for (int i = 0; i < first.cells().size(); i++) {
                Piece.Cell a = first.cells().get(i);
                Piece.Cell b = second.cells().get(i);
                if (a == null ? b != null : b == null || !a.hash().equals(b.hash())) {
                    return false;
                }
            }
            return true;
        }

        private static boolean overlaps(Piece piece, Piece other) {
            if (piece.source() == Piece.Source.NAME || other.source() == Piece.Source.NAME) {
                return true;
            }
            return piece.seen().world().equals(other.seen().world())
                    && piece.seen().place().distanceTo(other.seen().place()) <= 2 * Piece.MAX_SIDE;
        }
    }

    private static Piece.Layout layout(Random random) {
        int width = 1 + random.nextInt(3);
        int height = 1 + random.nextInt(2);
        List<Piece.@Nullable Cell> cells = new ArrayList<>();
        for (int i = 0; i < width * height; i++) {
            cells.add(
                    random.nextInt(5) == 0
                            ? null
                            : new Piece.Cell(POOL.get(random.nextInt(POOL.size())), random.nextInt(2)));
        }
        return new Piece.Layout(width, height, cells);
    }

    /** Where a layout hangs depends on it alone: the same wall seen again is where it was. */
    private static Picture.Seen seenFor(Piece.Layout layout) {
        int hash = layout.key().hashCode();
        String world = (hash & 1) == 0 ? Position.OVERWORLD : Position.NETHER;
        return new Picture.Seen(Picture.Kind.FRAME, PLACES[(hash >> 1) & 3], 64, PLACES[(hash >> 3) & 3], world);
    }

    @Test
    void keepingPiecesAsTheyComeLeavesWhatTheFullScanOfAllPairsLeaves() {
        for (long seed = 1; seed <= 300; seed++) {
            Random random = new Random(seed);
            MapArtPieces kept = new MapArtPieces(new PlaceQueue(), now -> {});
            FullScan scan = new FullScan();
            for (int step = 0; step < 120; step++) {
                Piece.Layout layout = layout(random);
                Picture.Seen seen = seenFor(layout);
                boolean named = random.nextInt(4) == 0;
                boolean decisive = random.nextBoolean();
                boolean expected;
                boolean actual;
                if (named) {
                    Piece piece = new Piece(layout, "", seen, step, Piece.Source.NAME);
                    piece.setNamesDecide(decisive);
                    expected = scan.seeNamePiece(piece, decisive);
                    actual = kept.seeNamePiece(new NamePieces.Found(layout, "", "a", decisive), seen, step);
                } else {
                    expected = scan.see(new Piece(layout, "", seen, step));
                    actual = kept.see(
                            new PieceDetector.Found(layout, "", seen.x(), seen.y(), seen.z()), seen.world(), step);
                }
                assertEquals(expected, actual, "seed " + seed + " step " + step);
                assertEquals(scan.pieces.keySet(), keys(kept), "seed " + seed + " step " + step);
            }
            // What was kept holds no part of another: the full scan finds nothing more to drop
            assertEquals(0, kept.dropSubPieces(0), "seed " + seed);
        }
    }

    @Test
    void aPieceThatMovesIsLookedAtAgainAgainstTheOthers() {
        MapArtPieces kept = new MapArtPieces(new PlaceQueue(), now -> {});
        Piece.Layout whole = new Piece.Layout(2, 1, List.of(new Piece.Cell("a", 0), new Piece.Cell("b", 0)));
        Piece.Layout part = new Piece.Layout(1, 1, List.of(new Piece.Cell("a", 0)));
        Picture.Seen far = new Picture.Seen(Picture.Kind.FRAME, 500, 64, 0, Position.OVERWORLD);
        assertTrue(kept.see(new PieceDetector.Found(whole, "", 0, 64, 0), Position.OVERWORLD, 0));
        assertTrue(kept.see(new PieceDetector.Found(part, "", far.x(), far.y(), far.z()), Position.OVERWORLD, 0));
        assertEquals(2, keys(kept).size());

        // The part is seen again beside the wall: it is a part of it
        assertFalse(kept.see(new PieceDetector.Found(part, "", 1, 64, 0), Position.OVERWORLD, 1));
        assertEquals(Set.of(whole.key()), keys(kept));
    }

    private static Set<String> keys(MapArtPieces pieces) {
        Set<String> keys = new TreeSet<>();
        pieces.list().forEach(piece -> keys.add(piece.key()));
        return keys;
    }
}
