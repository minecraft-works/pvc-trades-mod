package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.Position;

class PieceTest {
    private static final String SUNSET = "ed5e7a45bbc6c29b347d378dbef18583daada6d07991abdb5ba81a1ef6617ed7";
    private static final String CHESS = "754c159b5fdda4c0c54aaac33846db852cf544e1c9b35c6868172434556e42db";
    private static final Piece.Layout EXAMPLE = new Piece.Layout(
            2, 2, Arrays.asList(new Piece.Cell(SUNSET, 0), new Piece.Cell(CHESS, 0), null, new Piece.Cell(SUNSET, 1)));
    static final String EXAMPLE_KEY = "3b4183f22a7d3ce5defcf354e0d1b2cf25cdc7a8589fce34a7bd4ea37ae3b3ea";

    @TempDir
    Path folder;

    @Test
    void writesTheProtocolsExampleAndItsKey() {
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, -55, 68, 52, Position.OVERWORLD);

        assertEquals(Examples.json("http-map-art-piece"), new MapArtPieceReport(EXAMPLE, " Sunset ", seen).toJson());
        Contracts.assertValid("map-art-piece", new MapArtPieceReport(EXAMPLE, " Sunset ", seen).toJson());
        assertEquals(EXAMPLE_KEY, EXAMPLE.key());
        assertEquals(Set.of(SUNSET, CHESS), EXAMPLE.hashes());
        assertEquals(3, EXAMPLE.maps());
        assertEquals("2 × 2 maps", EXAMPLE.describe());
    }

    @Test
    void theWebsitesIndexSaysWhichPiecesItHas() {
        MapArtIndex index = MapArtIndex.parse(MapArtIndexTest.example());

        assertTrue(index.hasPiece(EXAMPLE_KEY));
        assertFalse(index.hasPiece(new Piece.Layout(1, 2, Arrays.asList(new Piece.Cell(SUNSET, 0), null)).key()));
    }

    @Test
    void refusesWhatIsNoPiece() {
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);
        Piece.Layout one = new Piece.Layout(2, 1, Arrays.asList(new Piece.Cell(SUNSET, 0), null));

        assertThrows(IllegalArgumentException.class, () -> new MapArtPieceReport(one, "", seen));
        assertThrows(IllegalArgumentException.class, () -> new Piece.Layout(17, 1, cells(17)));
        assertThrows(IllegalArgumentException.class, () -> new Piece.Layout(2, 2, cells(3)));
    }

    @Test
    void theCacheKeepsAWallOnceAndDropsTheSmallerPartsFoundFirst() {
        MapArtCache cache = Caches.open(folder);
        Piece.Layout part = new Piece.Layout(2, 1, List.of(new Piece.Cell(SUNSET, 0), new Piece.Cell(CHESS, 0)));
        Piece.Layout far = new Piece.Layout(2, 1, List.of(new Piece.Cell(SUNSET, 1), new Piece.Cell(CHESS, 0)));

        assertTrue(cache.seePiece(found(part, "", -55, 68, 52), Position.OVERWORLD, 0));
        assertTrue(cache.seePiece(found(far, "", 500, 68, 52), Position.NETHER, 0));
        assertFalse(cache.seePiece(found(part, "Sunset", -55, 68, 52), Position.OVERWORLD, 1_000));
        assertEquals("Sunset", cache.piece(part.key()).name());
        // The whole wall: the part found first goes, a picture of the same maps in the Nether stays
        assertTrue(cache.seePiece(found(EXAMPLE, "Sunset", -55, 68, 52), Position.OVERWORLD, 2_000));
        assertNull(cache.piece(part.key()));
        assertEquals(2, cache.pieces().size());
        assertEquals(Set.of(SUNSET, CHESS), cache.pieceHashes());

        cache.pieceSent(EXAMPLE_KEY, cache.piece(EXAMPLE_KEY).seen(), false, 3_000);
        assertEquals(Picture.State.PENDING, cache.piece(EXAMPLE_KEY).state());
        assertFalse(cache.piece(EXAMPLE_KEY).needsSending());
        cache.markOnSite(MapArtIndex.parse(MapArtIndexTest.example()), 4_000);
        assertEquals(Picture.State.ON_SITE, cache.piece(EXAMPLE_KEY).state());
        cache.save();

        MapArtCache again = Caches.open(folder);
        Piece kept = again.piece(EXAMPLE_KEY);
        assertEquals(EXAMPLE, kept.layout());
        assertEquals(new Picture.Seen(Picture.Kind.FRAME, -55, 68, 52, Position.OVERWORLD), kept.seen());
        assertEquals(Picture.State.ON_SITE, kept.state());
        // Removed from the website: it stays sent, never sent again by itself
        again.markOnSite(MapArtIndex.EMPTY, 5_000);
        assertEquals(Picture.State.SENT, again.piece(EXAMPLE_KEY).state());
        assertFalse(again.piece(EXAMPLE_KEY).needsSending());
    }

    @Test
    void keepsItsPicturesAndMapCountAsTheLayoutWorksThemOut() {
        String third = "ff".repeat(32);
        List<Piece.Layout> layouts = List.of(
                EXAMPLE,
                new Piece.Layout(
                        3,
                        2,
                        Arrays.asList(
                                null,
                                new Piece.Cell(third, 2),
                                new Piece.Cell(SUNSET, 0),
                                new Piece.Cell(third, 0),
                                null,
                                new Piece.Cell(SUNSET, 3))),
                new Piece.Layout(2, 1, Arrays.asList(null, null)),
                new Piece.Layout(1, 1, List.of(new Piece.Cell(CHESS, 1))));

        for (Piece.Layout layout : layouts) {
            Piece piece = new Piece(layout, "", SEEN, 0);
            assertEquals(layout.hashes(), piece.hashes());
            assertEquals(List.copyOf(layout.hashes()), List.copyOf(piece.hashes()));
            assertEquals(layout.maps(), piece.maps());
            assertSame(piece.hashes(), piece.hashes());
            assertThrows(
                    UnsupportedOperationException.class, () -> piece.hashes().add("x"));
        }
        // Cell order, each picture once; a frame without a map counts for none
        assertEquals(List.of(third, SUNSET), List.copyOf(new Piece(layouts.get(1), "", SEEN, 0).hashes()));
        assertEquals(4, new Piece(layouts.get(1), "", SEEN, 0).maps());
        assertEquals(0, new Piece(layouts.get(2), "", SEEN, 0).maps());
        assertTrue(new Piece(layouts.get(2), "", SEEN, 0).hashes().isEmpty());
    }

    @Test
    void aPieceIsPartOfABiggerOneHoldingItsMapsUnlessTheyAreTheSameSize() {
        MapArtCache cache = Caches.open(folder);
        String third = "ff".repeat(32);
        Piece.Layout whole = new Piece.Layout(
                3, 1, List.of(new Piece.Cell(SUNSET, 0), new Piece.Cell(CHESS, 0), new Piece.Cell(third, 0)));
        Piece.Layout part = new Piece.Layout(2, 1, List.of(new Piece.Cell(SUNSET, 1), new Piece.Cell(CHESS, 0)));
        Piece.Layout twin = new Piece.Layout(
                1, 3, List.of(new Piece.Cell(SUNSET, 0), new Piece.Cell(CHESS, 0), new Piece.Cell(third, 0)));
        Piece.Layout stranger =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(third, 0), new Piece.Cell("aa".repeat(32), 0)));
        cache.seePiece(found(whole, "", 0, 64, 0), Position.OVERWORLD, 0);
        cache.seePiece(found(twin, "", 5, 64, 0), Position.OVERWORLD, 0);
        // Another world holds the same maps: no part of it
        Piece nether = new Piece(part, "", new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.NETHER), 0);

        assertTrue(cache.isSubPiece(new Piece(part, "", SEEN, 0)));
        assertFalse(cache.isSubPiece(nether));
        assertFalse(cache.isSubPiece(new Piece(stranger, "", SEEN, 0)));
        assertFalse(cache.isSubPiece(cache.piece(whole.key())));
        assertFalse(cache.isSubPiece(cache.piece(twin.key())));
        // Maps held twice count as frames: this one has more frames than the wall has pictures
        Piece.Layout doubled = new Piece.Layout(
                2,
                2,
                List.of(
                        new Piece.Cell(SUNSET, 0),
                        new Piece.Cell(SUNSET, 0),
                        new Piece.Cell(CHESS, 0),
                        new Piece.Cell(third, 0)));
        assertFalse(cache.isSubPiece(new Piece(doubled, "", SEEN, 0)));
        assertFalse(cache.isSubPiece(new Piece(whole, "", SEEN, 0)));
    }

    private static final Picture.Seen SEEN = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);

    private static PieceDetector.Found found(Piece.Layout layout, String name, int x, int y, int z) {
        return new PieceDetector.Found(layout, name, x, y, z);
    }

    private static List<Piece.@Nullable Cell> cells(int count) {
        return java.util.Collections.nCopies(count, new Piece.Cell(SUNSET, 0));
    }
}
