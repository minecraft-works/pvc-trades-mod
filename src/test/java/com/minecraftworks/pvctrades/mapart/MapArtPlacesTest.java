package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.Position;

class MapArtPlacesTest {
    private static final String SUNSET = "ed5e7a45bbc6c29b347d378dbef18583daada6d07991abdb5ba81a1ef6617ed7";
    private static final String CHESS = "754c159b5fdda4c0c54aaac33846db852cf544e1c9b35c6868172434556e42db";
    private static final String PIECE_KEY = "3b4183f22a7d3ce5defcf354e0d1b2cf25cdc7a8589fce34a7bd4ea37ae3b3ea";

    @TempDir
    Path folder;

    private static Picture.Seen frame(int x, int y, int z, String world) {
        return new Picture.Seen(Picture.Kind.FRAME, x, y, z, world);
    }

    private static PlaceQueue.Entry picture(String hash, int x, int y, int z) {
        return new PlaceQueue.Entry(false, hash, new MapPlace(x, y, z, Position.OVERWORLD));
    }

    @Test
    void aPlaceWithinEightBlocksOnEveryAxisInTheSameWorldIsThatPlace() {
        MapPlace place = new MapPlace(0, 64, 0, Position.OVERWORLD);

        assertTrue(place.isNear(new MapPlace(8, 72, -8, Position.OVERWORLD)));
        assertFalse(place.isNear(new MapPlace(9, 64, 0, Position.OVERWORLD)));
        assertFalse(place.isNear(new MapPlace(0, 55, 0, Position.OVERWORLD)));
        assertFalse(place.isNear(new MapPlace(0, 64, -9, Position.OVERWORLD)));
        assertFalse(place.isNear(new MapPlace(0, 64, 0, Position.NETHER)));
        assertTrue(place.isNearAny(List.of(new MapPlace(100, 64, 0, Position.OVERWORLD), place)));
        assertEquals(null, MapPlace.of(new Picture.Seen(Picture.Kind.INVENTORY, 0, 64, 0, Position.OVERWORLD)));
    }

    @Test
    void writesTheProtocolsExample() {
        List<PlaceQueue.Entry> places = List.of(
                picture(SUNSET, 410, 72, -930),
                new PlaceQueue.Entry(false, CHESS, new MapPlace(13, 79, -96, Position.NETHER)),
                new PlaceQueue.Entry(true, PIECE_KEY, new MapPlace(-616, 38, -3712, Position.OVERWORLD)));

        assertEquals(Examples.json("http-map-art-seen"), PlaceQueue.toJson(places));
    }

    @Test
    void theQueueKeepsOnePlacePerFrameAndTheNewest() {
        PlaceQueue queue = new PlaceQueue();
        queue.add(picture(SUNSET, 0, 64, 0));
        queue.add(picture(SUNSET, 3, 66, 2));
        queue.add(picture(CHESS, 3, 66, 2));
        queue.add(new PlaceQueue.Entry(true, SUNSET, new MapPlace(0, 64, 0, Position.OVERWORLD)));
        assertEquals(3, queue.size());

        for (int i = 0; i < PlaceQueue.MAX; i++) {
            queue.add(picture(CHESS, 100 + 20 * i, 64, 0));
        }
        assertEquals(PlaceQueue.MAX, queue.size());
        List<PlaceQueue.Entry> next = queue.next();
        assertEquals(PlaceQueue.MAX_PER_REQUEST, next.size());
        // The oldest went first
        assertEquals(picture(CHESS, 100, 64, 0), next.getFirst());
        queue.remove(next);
        assertEquals(PlaceQueue.MAX - PlaceQueue.MAX_PER_REQUEST, queue.size());
        assertFalse(queue.isEmpty());
    }

    @Test
    void aSentPictureSeenInAFarFrameQueuesThatPlace() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        byte[] sunset = MapArtReportTest.examplePicture();
        Picture.Seen first = frame(-54, 67, 52, Position.OVERWORLD);
        cache.see(new MapArtCache.Sighting(SUNSET, 1, "Sunset", first), sunset, 0);
        // Not sent yet: no place to report
        cache.see(new MapArtCache.Sighting(SUNSET, 1, "", frame(400, 70, 0, Position.OVERWORLD)), sunset, 0);
        assertTrue(cache.placesDue().isEmpty());

        // Its first frame goes with it
        cache.sent(SUNSET, null, first, true, 1_000);
        assertEquals(
                List.of(new MapPlace(-54, 67, 52, Position.OVERWORLD)),
                cache.picture(SUNSET).reportedPlaces());
        cache.see(new MapArtCache.Sighting(SUNSET, 1, "", frame(-50, 60, 58, Position.OVERWORLD)), sunset, 2_000);
        cache.see(
                new MapArtCache.Sighting(
                        SUNSET, 1, "", new Picture.Seen(Picture.Kind.INVENTORY, 400, 70, 0, Position.OVERWORLD)),
                sunset,
                2_000);
        assertTrue(cache.placesDue().isEmpty());

        cache.see(new MapArtCache.Sighting(SUNSET, 1, "", frame(410, 72, -930, Position.OVERWORLD)), sunset, 3_000);
        cache.see(new MapArtCache.Sighting(SUNSET, 1, "", frame(412, 72, -930, Position.OVERWORLD)), sunset, 3_000);
        cache.see(new MapArtCache.Sighting(SUNSET, 1, "", frame(-54, 67, 52, Position.NETHER)), sunset, 3_000);
        List<PlaceQueue.Entry> due = cache.placesDue();
        assertEquals(
                List.of(
                        picture(SUNSET, 410, 72, -930),
                        new PlaceQueue.Entry(false, SUNSET, new MapPlace(-54, 67, 52, Position.NETHER))),
                due);

        cache.placesReported(due, 4_000);
        assertTrue(cache.placesDue().isEmpty());
        assertEquals(0, cache.placesWaiting());
        cache.see(new MapArtCache.Sighting(SUNSET, 1, "", frame(405, 70, -925, Position.OVERWORLD)), sunset, 5_000);
        assertTrue(cache.placesDue().isEmpty());
        cache.save();
        assertEquals(
                3,
                new MapArtCache(folder, Runnable::run)
                        .picture(SUNSET)
                        .reportedPlaces()
                        .size());
    }

    @Test
    void aPictureOnTheWebsiteFromOthersReportsItsFirstFrame() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        byte[] chess = MapArtReportTest.unlinkedPicture();
        cache.see(new MapArtCache.Sighting(CHESS, 2, "Chess", frame(0, 64, 0, Position.OVERWORLD)), chess, 0);
        cache.markOnSite(new MapArtIndex(List.of(), Set.of(CHESS), Map.of()), 0);

        cache.see(new MapArtCache.Sighting(CHESS, 2, "", frame(1, 64, 0, Position.OVERWORLD)), chess, 1_000);

        List<PlaceQueue.Entry> due = cache.placesDue();
        assertEquals(List.of(picture(CHESS, 1, 64, 0)), due);
        cache.placesDropped(due);
        assertTrue(cache.placesDue().isEmpty());
        assertTrue(cache.picture(CHESS).reportedPlaces().isEmpty());
    }

    @Test
    void aSentPieceSeenOnAFarWallQueuesItsTopLeftFrame() throws Exception {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        Piece.Layout layout = new Piece.Layout(2, 1, List.of(new Piece.Cell(SUNSET, 0), new Piece.Cell(CHESS, 0)));
        String key = layout.key();
        cache.seePiece(new PieceDetector.Found(layout, "", -55, 68, 52), Position.OVERWORLD, 0);
        cache.pieceSent(key, cache.piece(key).seen(), true, 1_000);
        cache.seePiece(new PieceDetector.Found(layout, "", -50, 68, 52), Position.OVERWORLD, 2_000);
        assertTrue(cache.placesDue().isEmpty());

        cache.seePiece(new PieceDetector.Found(layout, "", -616, 38, -3712), Position.OVERWORLD, 3_000);

        assertEquals(
                List.of(new PlaceQueue.Entry(true, key, new MapPlace(-616, 38, -3712, Position.OVERWORLD))),
                cache.placesDue());
        cache.placesReported(cache.placesDue(), 4_000);
        cache.save();
        assertTrue(Files.readString(folder.resolve("index.json")).contains("\"places\""));
        assertEquals(
                2,
                new MapArtCache(folder, Runnable::run)
                        .piece(key)
                        .reportedPlaces()
                        .size());
    }

    @Test
    void readsACacheFileOfBeforePlaces() throws Exception {
        MapArtCache cache = new MapArtCache(folder, Runnable::run);
        byte[] sunset = MapArtReportTest.examplePicture();
        cache.see(new MapArtCache.Sighting(SUNSET, 1, "", frame(0, 64, 0, Position.OVERWORLD)), sunset, 0);
        cache.sent(SUNSET, null, true, 0);
        cache.save();
        String index = Files.readString(folder.resolve("index.json"));
        assertFalse(index.contains("\"places\""));

        Picture kept = new MapArtCache(folder, Runnable::run).picture(SUNSET);

        assertTrue(kept.reportedPlaces().isEmpty());
        assertTrue(kept.isNewPlace(new MapPlace(0, 64, 0, Position.OVERWORLD)));
    }
}
