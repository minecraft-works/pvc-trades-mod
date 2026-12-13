package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.Position;

class MapArtReportTest {
    /** The linked example saw it in a trade window. */
    private static final Picture.Seen SEEN = new Picture.Seen(Picture.Kind.TRADE, -54, 67, 52, Position.OVERWORLD);

    /** The picture of the protocol's linked example, whose hash the map art index example lists. */
    static byte[] examplePicture() {
        return picture("http-map-art");
    }

    /** The picture of the protocol's example sent on its own. */
    static byte[] unlinkedPicture() {
        return picture("http-map-art-unlinked");
    }

    private static byte[] picture(String example) {
        String colors =
                Examples.json(example).getAsJsonObject("map").get("colors").getAsString();
        return MapColors.inflate(Base64.getDecoder().decode(colors));
    }

    /** The body without its colours, after checking they are the example's picture (any deflate level will do). */
    private static JsonObject withoutColors(JsonObject json, byte[] picture) {
        JsonObject map = json.getAsJsonObject("map");
        assertArrayEquals(
                picture,
                MapColors.inflate(Base64.getDecoder().decode(map.get("colors").getAsString())));
        map.remove("colors");
        return json;
    }

    @Test
    void writesTheProtocolsLinkedExample() {
        JsonObject example = Examples.json("http-map-art");
        Link sunset = Link.map(new Position(-56, 66, 55, Position.OVERWORLD), "Sunset", Link.Source.TRADE);

        JsonObject json = new MapArtReport(sunset, 4711, "Sunset", SEEN, examplePicture()).toJson();

        Contracts.assertValid("map-art-report", json);
        assertEquals(withoutColors(example, examplePicture()), withoutColors(json, examplePicture()));
    }

    @Test
    void writesTheProtocolsExampleOfAPictureOnItsOwn() {
        JsonObject example = Examples.json("http-map-art-unlinked");
        Picture.Seen seen = new Picture.Seen(Picture.Kind.FRAME, 812, 70, -1204, Position.OVERWORLD);

        JsonObject json = new MapArtReport(null, 902, " Chess ", seen, unlinkedPicture()).toJson();

        Contracts.assertValid("map-art-report", json);
        assertEquals(withoutColors(example, unlinkedPicture()), withoutColors(json, unlinkedPicture()));
    }

    @Test
    void aBundlesPictureSaysItsSlotAndSize() {
        Link garden = Link.bundle(
                new Position(-56.5, 66, 55, Position.OVERWORLD), "RED_BUNDLE", "Garden", 2, 4, Link.Source.HAND);

        JsonObject json = new MapArtReport(
                        garden,
                        12,
                        "n".repeat(200),
                        new Picture.Seen(Picture.Kind.FRAME, 1, 400, 2, Position.OVERWORLD),
                        examplePicture())
                .toJson();

        assertEquals(128, json.get("name").getAsString().length());
        assertEquals(320, json.getAsJsonObject("seen").get("y").getAsInt());
        assertEquals(-57, json.get("x").getAsInt());
        // A coloured bundle goes as the feed writes it
        assertEquals("RED_BUNDLE", json.getAsJsonObject("item").get("type").getAsString());
        assertEquals(2, json.get("part").getAsInt());
        assertEquals(4, json.get("parts").getAsInt());
        assertEquals(12, json.getAsJsonObject("map").get("id").getAsInt());
        Contracts.assertValid("map-art-report", json);
    }

    @Test
    void aPictureThatDoesntCompressStaysWithinTheWorkersLimit() {
        byte[] noise = new byte[MapColors.SIZE];
        Random random = new Random(1);
        for (int i = 0; i < noise.length; i++) {
            noise[i] = (byte) (4 + random.nextInt(MapColors.PALETTE_SIZE - 4));
        }
        Link link = Link.map(new Position(-56, 66, 55, Position.OVERWORLD), "n".repeat(200), Link.Source.TRADE);

        JsonObject json = new MapArtReport(link, Integer.MAX_VALUE, "n".repeat(200), SEEN, noise).toJson();

        int limit = Contracts.constants()
                .getAsJsonObject("SYNC_LIMITS")
                .get("MAX_MAP_ART_BYTES")
                .getAsInt();
        assertTrue(json.toString().getBytes(StandardCharsets.UTF_8).length <= limit);
        Contracts.assertValid("map-art-report", json);
    }

    @Test
    void refusesWhatTheWorkerWouldRefuse() {
        Link link = Link.map(new Position(0, 64, 0, Position.OVERWORLD), "", Link.Source.HAND);
        byte[] blank = new byte[MapColors.SIZE];
        Arrays.fill(blank, (byte) 3);

        assertThrows(IllegalArgumentException.class, () -> new MapArtReport(link, 1, "", SEEN, blank));
        assertThrows(IllegalArgumentException.class, () -> new MapArtReport(link, 1, "", SEEN, new byte[10]));
    }

    @Test
    void picturesAreKnownByTheirHashAndCheckedAsTheWorkerDoes() {
        byte[] picture = examplePicture();
        byte[] outside = picture.clone();
        outside[100] = (byte) 248;
        byte[] blank = new byte[MapColors.SIZE];

        assertEquals("ed5e7a45bbc6c29b347d378dbef18583daada6d07991abdb5ba81a1ef6617ed7", MapColors.hash(picture));
        assertTrue(MapColors.isPicture(picture));
        assertFalse(MapColors.isPicture(outside));
        assertFalse(MapColors.isPicture(blank));
        assertFalse(MapColors.isPicture(new byte[MapColors.SIZE - 1]));
    }

    @Test
    void inflatesOnlyAWholePicture() {
        byte[] picture = examplePicture();
        byte[] longer = Arrays.copyOf(picture, MapColors.SIZE + 1);

        assertArrayEquals(picture, MapColors.inflate(MapColors.deflate(picture)));
        assertThrows(IllegalArgumentException.class, () -> MapColors.inflate(MapColors.deflate(longer)));
        assertThrows(IllegalArgumentException.class, () -> MapColors.inflate(MapColors.deflate(new byte[5])));
        assertThrows(IllegalArgumentException.class, () -> MapColors.inflate(new byte[] {(byte) 0xff, 1, 2}));
    }
}
