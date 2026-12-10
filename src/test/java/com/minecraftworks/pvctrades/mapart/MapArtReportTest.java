package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Base64;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.Position;

class MapArtReportTest {
    /** The picture of the protocol's example, whose hash the map art index example lists. */
    static byte[] examplePicture() {
        String colors = Examples.json("http-map-art")
                .getAsJsonObject("map")
                .get("colors")
                .getAsString();
        return MapColors.inflate(Base64.getDecoder().decode(colors));
    }

    @Test
    void writesTheProtocolsExample() {
        JsonObject example = Examples.json("http-map-art");
        Link sunset = Link.map(new Position(-56, 66, 55, Position.OVERWORLD), "Sunset", Link.Source.TRADE);

        JsonObject json = new MapArtReport(sunset, 4711, examplePicture()).toJson();

        // The deflated bytes depend on the compressor: the same picture is what counts
        byte[] sent = Base64.getDecoder()
                .decode(json.getAsJsonObject("map").get("colors").getAsString());
        assertArrayEquals(examplePicture(), MapColors.inflate(sent));
        json.getAsJsonObject("map").remove("colors");
        example.getAsJsonObject("map").remove("colors");
        assertEquals(example, json);
    }

    @Test
    void aBundlesPictureSaysItsSlotAndSize() {
        Link garden = Link.bundle(
                new Position(-56.5, 66, 55, Position.OVERWORLD), "RED_BUNDLE", "Garden", 2, 4, Link.Source.HAND);

        JsonObject json = new MapArtReport(garden, 12, examplePicture()).toJson();

        assertEquals(-57, json.get("x").getAsInt());
        // A coloured bundle goes as the feed writes it
        assertEquals("RED_BUNDLE", json.getAsJsonObject("item").get("type").getAsString());
        assertEquals(2, json.get("part").getAsInt());
        assertEquals(4, json.get("parts").getAsInt());
        assertEquals(12, json.getAsJsonObject("map").get("id").getAsInt());
    }

    @Test
    void refusesWhatTheWorkerWouldRefuse() {
        Link link = Link.map(new Position(0, 64, 0, Position.OVERWORLD), "", Link.Source.HAND);
        byte[] blank = new byte[MapColors.SIZE];
        Arrays.fill(blank, (byte) 3);

        assertThrows(IllegalArgumentException.class, () -> new MapArtReport(link, 1, blank));
        assertThrows(IllegalArgumentException.class, () -> new MapArtReport(link, 1, new byte[10]));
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
