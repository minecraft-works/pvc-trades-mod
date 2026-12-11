package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

class MapArtListingTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);

    @TempDir
    Path folder;

    @Test
    void listsALargerPictureOnceNewestFirstAndSearchesNamesAndStatuses() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        List<String> hashes = new ArrayList<>();
        String[] names = {"Sunset", "Napoleon 0_0", "Napoleon 1_0", ""};
        for (int seed = 0; seed < names.length; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (5 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed + 1, names[seed], FRAME), colors, seed);
            hashes.add(hash);
        }
        Piece.Layout wall =
                new Piece.Layout(2, 1, List.of(new Piece.Cell(hashes.get(1), 0), new Piece.Cell(hashes.get(2), 0)));
        cache.seePiece(new PieceDetector.Found(wall, "Napoleon", 0, 64, 0), Position.OVERWORLD, 10);
        cache.sent(hashes.get(0), null, true, 20);
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(hashes.get(0)), Set.of()), 20);

        List<MapArtListing.Row> rows = MapArtListing.rows(cache);
        Function<MapArtListing.Row, MapArtListing.Status> status = row -> row.status(hashes.get(3)::equals, id -> null);

        assertEquals(
                List.of(wall.key(), hashes.get(3), hashes.get(0)),
                rows.stream().map(MapArtListing.Row::id).toList());
        assertEquals("2×1", rows.getFirst().size());
        assertEquals("", rows.get(1).size());
        assertEquals(
                List.of(MapArtListing.Status.NEW, MapArtListing.Status.SENDING, MapArtListing.Status.ON_SITE),
                rows.stream().map(status).toList());
        assertEquals(List.of(wall.key()), ids(MapArtListing.search(rows, " napo", status)));
        assertEquals(List.of(hashes.get(0)), ids(MapArtListing.search(rows, "on site", status)));
        assertEquals(rows, MapArtListing.search(rows, "", status));
        assertEquals(
                "3 pictures: 1 on site, 1 sending, 1 new",
                MapArtListing.summary(rows.size(), MapArtListing.counts(rows, status)));
    }

    @Test
    void aFailureWinsOverTheQueueAndTheStateSaysTheRest() {
        Piece.Layout one = new Piece.Layout(1, 1, List.of(new Piece.Cell("a", 0)));
        MapArtListing.Row pending =
                new MapArtListing.Row("a", false, "", one, Picture.State.PENDING, FRAME, 0, 0, null);
        MapArtListing.Row sent = new MapArtListing.Row("a", false, "", one, Picture.State.SENT, FRAME, 0, 0, null);

        assertEquals(MapArtListing.Status.FAILED, pending.status(id -> true, id -> "refused"));
        assertEquals(MapArtListing.Status.WAITING, pending.status(id -> false, id -> null));
        assertEquals(MapArtListing.Status.SENT, sent.status(id -> false, id -> null));
        assertEquals("1 picture", MapArtListing.summary(1, java.util.Map.of()));
    }

    private static List<String> ids(List<MapArtListing.Row> rows) {
        return rows.stream().map(MapArtListing.Row::id).toList();
    }
}
