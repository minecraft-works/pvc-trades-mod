package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.route.Position;

class MapArtListingTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 0, 64, 0, Position.OVERWORLD);

    @TempDir
    Path folder;

    private MapArtCache cache;

    /** Pictures with these names, seen one a millisecond in this order. */
    private List<String> pictures(String... names) {
        cache = new MapArtCache(folder, Runnable::run);
        List<String> hashes = new ArrayList<>();
        for (int seed = 0; seed < names.length; seed++) {
            byte[] colors = new byte[MapColors.SIZE];
            Arrays.fill(colors, (byte) (5 + seed));
            String hash = MapColors.hash(colors);
            cache.see(new MapArtCache.Sighting(hash, seed + 1, names[seed], FRAME), colors, seed);
            hashes.add(hash);
        }
        return hashes;
    }

    private static Piece.Layout row(String... hashes) {
        List<Piece.@Nullable Cell> cells = new ArrayList<>();
        for (String hash : hashes) {
            cells.add(new Piece.Cell(hash, 0));
        }
        return new Piece.Layout(hashes.length, 1, cells);
    }

    private void wall(Piece.Layout layout, String name, long now) {
        cache.seePiece(new PieceDetector.Found(layout, name, 0, 64, 0), Position.OVERWORLD, now);
    }

    private static MapArtIndex site(Set<String> gallery, MapArtIndex.SitePiece... pieces) {
        Map<String, MapArtIndex.SitePiece> shown = new LinkedHashMap<>();
        for (MapArtIndex.SitePiece piece : pieces) {
            shown.put(piece.key(), piece);
        }
        return new MapArtIndex(List.of(), gallery, shown);
    }

    private static MapArtIndex.SitePiece sitePiece(Piece.Layout layout, String name) {
        return new MapArtIndex.SitePiece(layout.key(), name, layout, null, 1_000);
    }

    private static MapArtListing.Status notQueued(MapArtListing.Row row) {
        return row.status(id -> false, id -> null);
    }

    private static List<String> ids(List<MapArtListing.Row> rows) {
        return rows.stream().map(MapArtListing.Row::id).toList();
    }

    @Test
    void listsALargerPictureOnceNewestFirstAndSearchesNamesAndStatuses() {
        List<String> hashes = pictures("Sunset", "Napoleon 0_0", "Napoleon 1_0", "");
        Piece.Layout wall = row(hashes.get(1), hashes.get(2));
        wall(wall, "Napoleon", 10);
        cache.sent(hashes.get(0), null, true, 20);
        cache.markOnSite(site(Set.of(hashes.get(0))), 20);

        List<MapArtListing.Row> rows = MapArtListing.rows(cache, null);
        Function<MapArtListing.Row, MapArtListing.Status> status = row -> row.status(hashes.get(3)::equals, id -> null);

        assertEquals(List.of(wall.key(), hashes.get(3), hashes.get(0)), ids(rows));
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
    void showsTheWebsitesLayoutInsteadOfTheOneItReplaced() {
        List<String> hashes = pictures("a", "b", "c", "d");
        // The mod saw a, b, c side by side; on the website someone laid out b and c by hand, turned
        wall(row(hashes.get(0), hashes.get(1), hashes.get(2)), "Mine", 10);
        Piece.Layout byHand =
                new Piece.Layout(1, 2, List.of(new Piece.Cell(hashes.get(2), 1), new Piece.Cell(hashes.get(1), 0)));

        List<MapArtListing.Row> rows = MapArtListing.rows(cache, site(Set.of(), sitePiece(byHand, "Fixed")));

        // a is listed alone: no larger picture listed holds it any longer
        assertEquals(List.of(byHand.key(), hashes.get(3), hashes.get(0)), ids(rows));
        MapArtListing.Row fixed = rows.getFirst();
        assertTrue(fixed.site());
        assertEquals("Fixed", fixed.name());
        assertEquals("1×2", fixed.size());
        assertEquals(byHand, fixed.layout());
        assertEquals(MapArtListing.Status.ON_SITE, fixed.status(id -> true, id -> "failed"));
        assertEquals(List.of(byHand.key()), ids(MapArtListing.search(rows, "fixed", MapArtListingTest::notQueued)));
    }

    @Test
    void theWebsitesLayoutOfTheModsOwnPieceKeepsWhereItWasSeen() {
        List<String> hashes = pictures("a", "b");
        Piece.Layout wall = row(hashes.get(0), hashes.get(1));
        wall(wall, "Mine", 10);

        List<MapArtListing.Row> rows = MapArtListing.rows(cache, site(Set.of(), sitePiece(wall, "Theirs")));

        assertEquals(List.of(wall.key()), ids(rows));
        assertTrue(rows.getFirst().site());
        assertEquals("Theirs", rows.getFirst().name());
        assertEquals(FRAME, rows.getFirst().seen());
    }

    @Test
    void aPieceRemovedOnTheWebsiteGoesButOneNeverPublishedStays() {
        List<String> hashes = pictures("a", "b", "c", "d", "e", "f");
        Piece.Layout removed = row(hashes.get(0), hashes.get(1));
        Piece.Layout waiting = row(hashes.get(2), hashes.get(3));
        Piece.Layout fresh = row(hashes.get(4), hashes.get(5));
        wall(removed, "", 10);
        wall(waiting, "", 11);
        wall(fresh, "", 12);
        cache.pieceSent(removed.key(), cache.piece(removed.key()).seen(), true, 20);
        cache.pieceSent(waiting.key(), cache.piece(waiting.key()).seen(), false, 20);
        cache.markOnSite(site(Set.of(), sitePiece(removed, "")), 30);
        assertEquals(Picture.State.ON_SITE, cache.piece(removed.key()).state());

        cache.markOnSite(MapArtIndex.EMPTY, 40);
        List<MapArtListing.Row> rows = MapArtListing.rows(cache, MapArtIndex.EMPTY);

        assertTrue(cache.piece(removed.key()).isRemovedOnSite());
        // Its maps show on their own; the one waiting for review and the new one stay
        assertEquals(List.of(fresh.key(), waiting.key(), hashes.get(1), hashes.get(0)), ids(rows));
        assertEquals(MapArtListing.Status.WAITING, notQueued(rows.get(1)));
        // Kept so across sessions, and listed again once the website shows it again
        cache.save();
        MapArtCache again = new MapArtCache(folder, Runnable::run);
        assertTrue(again.piece(removed.key()).isRemovedOnSite());
        again.markOnSite(site(Set.of(), sitePiece(removed, "")), 50);
        assertEquals(
                removed.key(), ids(MapArtListing.rows(again, MapArtIndex.EMPTY)).get(2));
    }

    @Test
    void leavesOutTheWebsitesPiecesOfMapsNotCollectedHere() {
        List<String> hashes = pictures("a");
        Piece.Layout elsewhere = row("0".repeat(64), "1".repeat(64));

        List<MapArtListing.Row> rows = MapArtListing.rows(cache, site(Set.of(), sitePiece(elsewhere, "Far away")));

        assertEquals(List.of(hashes.getFirst()), ids(rows));
    }

    @Test
    void aFailureWinsOverTheQueueAndTheStateSaysTheRest() {
        Piece.Layout one = new Piece.Layout(1, 1, List.of(new Piece.Cell("a", 0)));
        MapArtListing.Row pending =
                new MapArtListing.Row("a", false, false, "", one, Picture.State.PENDING, FRAME, 0, 0, null);
        MapArtListing.Row sent =
                new MapArtListing.Row("a", false, false, "", one, Picture.State.SENT, FRAME, 0, 0, null);

        assertEquals(MapArtListing.Status.FAILED, pending.status(id -> true, id -> "refused"));
        assertEquals(MapArtListing.Status.WAITING, pending.status(id -> false, id -> null));
        assertEquals(MapArtListing.Status.SENT, sent.status(id -> false, id -> null));
        assertEquals("1 picture", MapArtListing.summary(1, Map.of()));
    }
}
