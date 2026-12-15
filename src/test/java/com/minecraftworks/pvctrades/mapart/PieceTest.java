package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    private static PieceDetector.Found found(Piece.Layout layout, String name, int x, int y, int z) {
        return new PieceDetector.Found(layout, name, x, y, z);
    }

    private static List<Piece.@Nullable Cell> cells(int count) {
        return java.util.Collections.nCopies(count, new Piece.Cell(SUNSET, 0));
    }
}
