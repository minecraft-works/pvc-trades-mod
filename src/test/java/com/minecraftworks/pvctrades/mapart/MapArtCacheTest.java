package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        return new MapArtCache(folder, Runnable::run);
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
        assertArrayEquals(sunset, again.colors(hash));
        assertNull(again.colors("0".repeat(64)));
    }

    @Test
    void aTradeWindowLinksItsMapsExactlyAndTheirBundles() {
        MapArtCache cache = cache();
        byte[] garden = picture(2);
        String hash = MapColors.hash(garden);
        Link slot = Link.bundle(SHOP, Link.BUNDLE, "Garden", 1, 3, Link.Source.TRADE);
        Picture.Bundle bundle = new Picture.Bundle(Link.BUNDLE, "Garden", 1, 3);

        // Offered before its picture came: linked once a frame shows it
        cache.offer(9, slot, bundle, 1_000);
        assertEquals(slot, cache.offered(9));
        cache.see(sighting(garden, 9, "", FRAME), garden, 2_000);
        assertEquals(slot, cache.picture(hash).link());
        assertEquals(Picture.State.NEW, cache.picture(hash).state());
        assertTrue(cache.picture(hash).isLinked());

        byte[] shelf = picture(3);
        cache.see(sighting(shelf, 10, "Shelf", FRAME), shelf, 3_000);
        cache.offer(10, null, bundle, 3_000);
        assertEquals(bundle, cache.picture(MapColors.hash(shelf)).bundle());
        assertNull(cache.picture(MapColors.hash(shelf)).link());
        assertTrue(cache.links().contains(slot));
    }

    @Test
    void namesLinkUntilABetterLinkComes() {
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

        Link hand = Link.map(SHOP, "Other", Link.Source.HAND);
        cache.link(hash, hand, 2_000);
        assertEquals(0, cache.linkByName(shops, 2_000).size());
        assertEquals(hand, cache.picture(hash).link());
        cache.link(hash, null, 3_000);
        assertEquals(Picture.State.NEW, cache.picture(hash).state());
    }

    @Test
    void followsAPictureFromSentToOnTheWebsite() {
        MapArtCache cache = cache();
        byte[] sunset = MapArtReportTest.examplePicture();
        String hash = MapColors.hash(sunset);
        Link link = Link.map(SHOP, "Sunset", Link.Source.HAND);
        cache.see(sighting(sunset, 4711, "Sunset", FRAME), sunset, 1_000);
        assertTrue(cache.picture(hash).canAdd());

        // On its own, waiting for review: nothing to add until it is linked
        cache.sent(hash, null, false, 2_000);
        assertEquals(Picture.State.PENDING, cache.picture(hash).state());
        assertFalse(cache.picture(hash).canAdd());
        cache.link(hash, link, 2_000);
        assertTrue(cache.picture(hash).needsLink());
        cache.sent(hash, link, true, 2_500);
        assertFalse(cache.picture(hash).canAdd());

        // The index lists it in the gallery and for the item
        cache.markOnSite(MapArtIndex.parse(MapArtIndexTest.example()), 3_000);
        assertEquals(Picture.State.ON_SITE, cache.picture(hash).state());
        assertTrue(cache.picture(hash).isLinkOnSite());
        // Linked to the same item again: still there; to another, its link can be added
        cache.link(hash, Link.map(SHOP, "Sunset", Link.Source.TRADE), 4_000);
        assertTrue(cache.picture(hash).isLinkOnSite());
        cache.link(hash, Link.map(SHOP, "Elsewhere", Link.Source.HAND), 4_500);
        assertTrue(cache.picture(hash).needsLink());
        cache.markOnSite(MapArtIndex.parse(MapArtIndexTest.example()), 4_600);
        assertTrue(cache.picture(hash).needsLink());
        assertEquals(Picture.State.ON_SITE, cache.picture(hash).state());

        // Gone from the website: it may be sent again
        cache.markOnSite(MapArtIndex.EMPTY, 5_000);
        assertEquals(Picture.State.NEW, cache.picture(hash).state());
        assertNull(cache.picture(hash).sentLink());
        assertTrue(cache.picture(hash).canAdd());
        assertFalse(cache.picture(hash).needsLink());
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
        assertFalse(cache.picture(hash).canAdd());
        cache.link(hash, Link.map(SHOP, "Chess", Link.Source.HAND), 4_000);
        assertTrue(cache.picture(hash).needsLink());
        cache.sent(hash, Link.map(SHOP, "Chess", Link.Source.HAND), false, 5_000);
        assertFalse(cache.picture(hash).canAdd());
        cache.save();
        Picture kept = cache().picture(hash);
        assertEquals(Picture.State.ON_SITE, kept.state());
        assertEquals("Chess", kept.sentLink().name());
    }

    @Test
    void aForgottenPictureIsNotCollectedAgain() {
        MapArtCache cache = cache();
        byte[] mine = picture(5);
        String hash = MapColors.hash(mine);
        cache.see(sighting(mine, 1, "", BAG), mine, 1_000);
        cache.save();

        cache.forget(hash, 2_000);

        assertNull(cache.picture(hash));
        assertNull(cache.byMapId(1));
        assertTrue(cache.isForgotten(hash));
        assertFalse(cache.see(sighting(mine, 2, "", FRAME), mine, 3_000));
        assertTrue(cache.pictures().isEmpty());
        assertFalse(Files.exists(folder.resolve("pictures").resolve(hash + ".bin")));
    }

    @Test
    void pastItsLimitTheOldestUnlinkedPicturesGo() {
        MapArtCache cache = new MapArtCache(folder, Runnable::run, 3);
        byte[] linked = picture(10);
        cache.see(sighting(linked, 10, "", FRAME), linked, 0);
        cache.link(MapColors.hash(linked), Link.map(SHOP, "Kept", Link.Source.HAND), 0);
        for (int seed = 11; seed <= 14; seed++) {
            byte[] colors = picture(seed);
            cache.see(sighting(colors, seed, "", FRAME), colors, seed * MapArtCache.LAST_SEEN_STEP_MS);
        }

        List<Picture> kept = cache.pictures();

        assertEquals(3, cache.size());
        assertEquals(
                List.of(MapColors.hash(picture(14)), MapColors.hash(picture(13)), MapColors.hash(linked)),
                kept.stream().map(Picture::hash).toList());
    }

    @Test
    void keepsLinksBundlesAndForgottenPicturesAcrossSessions() {
        MapArtCache cache = cache();
        byte[] garden = picture(20);
        byte[] gone = picture(21);
        Link slot = Link.bundle(SHOP, "RED_BUNDLE", "Garden", 1, 3, Link.Source.TRADE);
        Picture.Bundle bundle = new Picture.Bundle("RED_BUNDLE", "Garden", 1, 3);
        Picture.Seen trade = new Picture.Seen(Picture.Kind.TRADE, 5, 64, 5, Position.NETHER);
        cache.offer(7, slot, bundle, 0);
        cache.see(sighting(garden, 7, "", BAG), garden, 0);
        // A frame tells where it hangs; a trade window later doesn't take its place
        cache.see(sighting(garden, 7, "", FRAME), garden, 1_000);
        cache.see(sighting(garden, 7, "", trade), garden, 2_000);
        cache.see(sighting(gone, 8, "", BAG), gone, 0);
        cache.forget(MapColors.hash(gone), 0);
        cache.save();

        MapArtCache again = cache();
        Picture kept = again.picture(MapColors.hash(garden));

        assertEquals(slot, kept.link());
        assertEquals(bundle, kept.bundle());
        assertEquals(FRAME, kept.seen());
        assertEquals(Picture.State.NEW, kept.state());
        assertEquals(slot, again.offered(7));
        assertTrue(again.isForgotten(MapColors.hash(gone)));
        assertEquals("item frame at -56 67 57", FRAME.describe());
        assertEquals("in your inventory at 0 64 0", BAG.describe());
        assertEquals("in a trade window at 5 64 5 in the Nether", trade.describe());
        assertEquals(
                "in your inventory at 1 2 3 in the End",
                new Picture.Seen(Picture.Kind.INVENTORY, 1, 2, 3, Position.END).describe());
    }

    @Test
    void remembersWhenTheGalleryLastOpened() {
        MapArtCache cache = cache();

        assertEquals(0, cache.openGallery(5_000));
        cache.save();

        assertEquals(5_000, cache().openGallery(6_000));
    }

    @Test
    void namesAServersFolderSafely() {
        assertEquals("play.peacefulvanilla.club_25565", MapArtCache.folderName(" Play.PeacefulVanilla.club:25565"));
        assertEquals("server", MapArtCache.folderName(".."));
        assertEquals("_etc_passwd", MapArtCache.folderName("/etc/passwd"));
    }

    @Test
    void startsAfreshFromAnUnreadableIndex() throws Exception {
        Files.writeString(folder.resolve("index.json"), "{not json");

        assertTrue(cache().pictures().isEmpty());

        Files.writeString(folder.resolve("index.json"), "{\"v\":2}");
        assertTrue(cache().pictures().isEmpty());
    }
}
