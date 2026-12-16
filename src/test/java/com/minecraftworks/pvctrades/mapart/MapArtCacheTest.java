package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

class MapArtCacheTest {
    private static final Position SHOP = new Position(-56, 66, 55, Position.OVERWORLD);
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, -56, 67, 57, Position.OVERWORLD);
    private static final Picture.Seen BAG = new Picture.Seen(Picture.Kind.INVENTORY, 0, 64, 0, Position.OVERWORLD);

    @TempDir
    Path folder;

    /** A picture of one colour, different for each seed. */
    private static byte[] picture(int seed) {
        byte[] colors = new byte[MapColors.SIZE];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = (byte) (4 + (i * 7 + seed) % 200);
        }
        colors[0] = (byte) seed;
        return colors;
    }

    private static MapArtCache.Sighting sighting(byte[] colors, int mapId, String name, Picture.Seen seen) {
        return new MapArtCache.Sighting(MapColors.hash(colors), mapId, name, seen);
    }

    private MapArtCache cache() {
        return Caches.open(folder);
    }

    @Test
    void keepsPicturesOnDiskAcrossSessions() {
        MapArtCache cache = cache();
        byte[] sunset = picture(1);
        String hash = MapColors.hash(sunset);

        assertTrue(cache.see(sighting(sunset, 4711, "Sunset", FRAME), sunset, 1_000));
        assertFalse(cache.see(sighting(sunset, 4712, "", BAG), sunset, 2_000));
        cache.saveIfDue(1_000 + MapArtCache.SAVE_DELAY_MS - 1);
        assertFalse(Files.exists(folder.resolve("index.json")));
        cache.saveIfDue(1_000 + MapArtCache.SAVE_DELAY_MS);
        assertTrue(Files.exists(folder.resolve("pictures").resolve(hash + ".bin")));

        MapArtCache again = cache();
        Picture kept = again.picture(hash);
        assertEquals("Sunset", kept.name());
        assertEquals(List.of(4711, 4712), List.copyOf(kept.mapIds()));
        assertEquals(4711, kept.mapId());
        // The frame's place stays: the inventory only tells where the player was
        assertEquals(FRAME, kept.seen());
        assertEquals(Picture.State.NEW, kept.state());
        assertEquals(hash, again.byMapId(4712).hash());
        assertArrayEquals(sunset, Caches.read(again, folder, hash));
        assertNull(Caches.read(again, folder, "0".repeat(64)));
    }

    @Test
    void aTradeWindowLinksItsMapsExactly() {
        MapArtCache cache = cache();
        byte[] garden = picture(2);
        String hash = MapColors.hash(garden);
        Link slot = Link.bundle(SHOP, Link.BUNDLE, "Garden", 1, 3, Link.Source.TRADE);

        // Offered before its picture came: linked once a frame shows it
        cache.offer(9, slot, 1_000);
        assertEquals(slot, cache.offered(9));
        cache.see(sighting(garden, 9, "", FRAME), garden, 2_000);
        assertEquals(slot, cache.picture(hash).link());
        assertEquals(Picture.State.NEW, cache.picture(hash).state());

        // Offered after: linked at once
        byte[] shelf = picture(3);
        Link map = Link.map(SHOP, "Shelf", Link.Source.TRADE);
        cache.see(sighting(shelf, 10, "Shelf", FRAME), shelf, 3_000);
        cache.offer(10, map, 3_000);
        assertEquals(map, cache.picture(MapColors.hash(shelf)).link());
    }

    @Test
    void namesLinkUntilATradeWindowLinksExactly() {
        MapArtCache cache = cache();
        byte[] shelf = picture(4);
        String hash = MapColors.hash(shelf);
        ShopDeals.Offer offer = new ShopDeals.Offer(
                "Shelf", 1, List.of(new Stop.Cost("Diamond", 1)), 1, null, null, false, "FILLED_MAP", "Shelf");
        List<ShopDeals.Shop> shops = List.of(new ShopDeals.Shop(SHOP, null, "Ann", List.of(offer)));

        cache.see(sighting(shelf, 5, "Shelf", FRAME), shelf, 1_000);
        assertEquals(0, cache.linkByName(List.of(), 1_000).size());
        assertEquals(0, cache.linkByName(shops, List.of("0".repeat(64)), 1_000).size());
        assertEquals(1, cache.linkByName(shops, List.of(hash), 1_000).size());
        assertEquals(Link.Source.NAME, cache.picture(hash).link().source());
        assertEquals(0, cache.linkByName(shops, 1_000).size());

        Link exact = Link.map(SHOP, "Other", Link.Source.TRADE);
        cache.offer(5, exact, 2_000);
        assertEquals(0, cache.linkByName(shops, 2_000).size());
        assertEquals(exact, cache.picture(hash).link());
    }

    @Test
    void followsAPictureFromSentToOnTheWebsite() {
        MapArtCache cache = cache();
        byte[] sunset = MapArtReportTest.examplePicture();
        String hash = MapColors.hash(sunset);
        Link link = Link.map(SHOP, "Sunset", Link.Source.TRADE);
        cache.see(sighting(sunset, 4711, "Sunset", FRAME), sunset, 1_000);
        assertTrue(cache.picture(hash).needsSending());

        // On its own, waiting for review: nothing to send until it is linked
        cache.sent(hash, null, false, 2_000);
        assertEquals(Picture.State.PENDING, cache.picture(hash).state());
        assertFalse(cache.picture(hash).needsSending());
        cache.offer(4711, link, 2_000);
        assertTrue(cache.picture(hash).needsLink());
        cache.sent(hash, link, true, 2_500);
        assertFalse(cache.picture(hash).needsSending());

        // The index lists it in the gallery and for the item
        cache.markOnSite(MapArtIndex.parse(MapArtIndexTest.example()), 3_000);
        assertEquals(Picture.State.ON_SITE, cache.picture(hash).state());
        assertTrue(cache.picture(hash).isLinkOnSite());

        // Removed from the website: it stays sent and isn't sent again by itself
        cache.markOnSite(MapArtIndex.EMPTY, 4_000);
        assertEquals(Picture.State.SENT, cache.picture(hash).state());
        assertFalse(cache.picture(hash).needsSending());

        // Offered as another item: that link is sent
        cache.offer(4711, Link.map(SHOP, "Elsewhere", Link.Source.TRADE), 5_000);
        assertTrue(cache.picture(hash).needsSending());
    }

    @Test
    void aPictureSentOnItsOwnIsOnTheWebsiteFromTheGallery() {
        MapArtCache cache = cache();
        byte[] chess = MapArtReportTest.unlinkedPicture();
        String hash = MapColors.hash(chess);
        cache.see(sighting(chess, 902, "Chess", FRAME), chess, 1_000);
        cache.sent(hash, null, true, 2_000);
        assertEquals(Picture.State.SENT, cache.picture(hash).state());
        cache.save();

        cache.markOnSite(MapArtIndex.parse(MapArtIndexTest.example()), 3_000);

        assertEquals(Picture.State.ON_SITE, cache.picture(hash).state());
        assertFalse(cache.picture(hash).needsSending());
        Link chessLink = Link.map(SHOP, "Chess", Link.Source.TRADE);
        cache.offer(902, chessLink, 4_000);
        assertTrue(cache.picture(hash).needsLink());
        cache.sent(hash, chessLink, false, 5_000);
        assertFalse(cache.picture(hash).needsSending());
        cache.save();
        Picture kept = cache().picture(hash);
        assertEquals(Picture.State.ON_SITE, kept.state());
        assertEquals("Chess", kept.sentLink().name());
    }

    @Test
    void aPictureForgottenInAnEarlierVersionIsNotCollectedAgain() throws Exception {
        MapArtCache cache = cache();
        byte[] mine = picture(5);
        String hash = MapColors.hash(mine);
        cache.see(sighting(mine, 1, "", BAG), mine, 1_000);
        cache.save();
        Path index = folder.resolve("index.json");
        Files.writeString(index, Files.readString(index).replace("\"state\":\"new\"", "\"state\":\"forgotten\""));

        MapArtCache again = cache();

        assertNull(again.picture(hash));
        assertNull(again.byMapId(1));
        assertTrue(again.isForgotten(hash));
        assertFalse(again.see(sighting(mine, 2, "", FRAME), mine, 3_000));
        assertTrue(again.pictures().isEmpty());
    }

    @Test
    void pastItsLimitTheOldestUnlinkedPicturesGo() {
        MapArtCache cache = Caches.open(folder, 3);
        byte[] linked = picture(10);
        cache.see(sighting(linked, 10, "", FRAME), linked, 0);
        cache.offer(10, Link.map(SHOP, "Kept", Link.Source.TRADE), 0);
        for (int seed = 11; seed <= 14; seed++) {
            byte[] colors = picture(seed);
            cache.see(sighting(colors, seed, "", FRAME), colors, seed * MapArtCache.LAST_SEEN_STEP_MS);
        }

        List<Picture> kept = cache.pictures();

        assertEquals(3, kept.size());
        assertEquals(
                List.of(MapColors.hash(picture(14)), MapColors.hash(picture(13)), MapColors.hash(linked)),
                kept.stream().map(Picture::hash).toList());
    }

    @Test
    void keepsLinksAndPlacesAcrossSessions() {
        MapArtCache cache = cache();
        byte[] garden = picture(20);
        Link slot = Link.bundle(SHOP, "RED_BUNDLE", "Garden", 1, 3, Link.Source.TRADE);
        Picture.Seen trade = new Picture.Seen(Picture.Kind.TRADE, 5, 64, 5, Position.NETHER);
        cache.offer(7, slot, 0);
        cache.see(sighting(garden, 7, "", BAG), garden, 0);
        // A frame tells where it hangs; a trade window later doesn't take its place
        cache.see(sighting(garden, 7, "", FRAME), garden, 1_000);
        cache.see(sighting(garden, 7, "", trade), garden, 2_000);
        cache.save();

        MapArtCache again = cache();
        Picture kept = again.picture(MapColors.hash(garden));

        assertEquals(slot, kept.link());
        assertEquals(FRAME, kept.seen());
        assertEquals(Picture.State.NEW, kept.state());
        assertEquals(slot, again.offered(7));
        assertEquals("item frame at -56 67 57", FRAME.describe());
        assertEquals("in your inventory at 0 64 0", BAG.describe());
        assertEquals("in a trade window at 5 64 5 in the Nether", trade.describe());
        assertEquals(
                "in your inventory at 1 2 3 in the End",
                new Picture.Seen(Picture.Kind.INVENTORY, 1, 2, 3, Position.END).describe());
    }

    @Test
    void namesAServersFolderSafely() {
        assertEquals("play.peacefulvanilla.club_25565", MapArtFiles.folderName(" Play.PeacefulVanilla.club:25565"));
        assertEquals("server", MapArtFiles.folderName(".."));
        assertEquals("_etc_passwd", MapArtFiles.folderName("/etc/passwd"));
    }

    @Test
    void startsAfreshFromAnUnreadableIndex() throws Exception {
        Files.writeString(folder.resolve("index.json"), "{not json");

        assertTrue(cache().pictures().isEmpty());

        Files.writeString(folder.resolve("index.json"), "{\"v\":2}");
        assertTrue(cache().pictures().isEmpty());
    }

    @Test
    void sightingsAndFramesChangeNothingToSend() {
        MapArtCache cache = cache();
        byte[] sunset = picture(1);
        cache.see(sighting(sunset, 4711, "Sunset", FRAME), sunset, 1_000);
        long sending = cache.sendRevision();
        long shown = cache.revision();
        List<Picture> pictures = cache.pictures();

        // Seen elsewhere, a minute later, by another map id; its frame remembered
        Picture.Seen other = new Picture.Seen(Picture.Kind.FRAME, 9, 70, 9, Position.OVERWORLD);
        cache.see(sighting(sunset, 4712, "Sunset", other), sunset, 1_000 + MapArtCache.LAST_SEEN_STEP_MS);
        cache.rememberFrame(
                new FrameMemory.Frame(Position.OVERWORLD, 9, 70, 9, "north", 0, MapColors.hash(sunset), 4712, "", 0),
                1_000);
        assertEquals(sending, cache.sendRevision());
        assertTrue(cache.revision() > shown, "the list shows where it was seen");
        assertSame(pictures, cache.pictures(), "the same pictures: not listed again");

        byte[] moon = picture(2);
        cache.see(sighting(moon, 4713, "", BAG), moon, 2_000);
        assertTrue(cache.sendRevision() > sending);
        assertEquals(
                List.of(MapColors.hash(moon), MapColors.hash(sunset)),
                cache.pictures().stream().map(Picture::hash).toList());
    }
}
