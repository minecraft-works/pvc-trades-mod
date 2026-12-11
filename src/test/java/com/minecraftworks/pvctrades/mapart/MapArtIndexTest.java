package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;

class MapArtIndexTest {
    private static final String SUNSET = "ed5e7a45bbc6c29b347d378dbef18583daada6d07991abdb5ba81a1ef6617ed7";
    private static final Position SHOP = new Position(-56, 66, 55, Position.OVERWORLD);

    /** docs/map-art/example-index.json of the web app, copied to the test resources. */
    static String example() {
        try (InputStream in =
                Objects.requireNonNull(MapArtIndexTest.class.getResourceAsStream("/map-art/example-index.json"))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void readsTheWebAppsExample() {
        MapArtIndex index = MapArtIndex.parse(example());

        assertEquals(1, index.shops().size());
        MapArtIndex.Shop shop = index.shops().getFirst();
        assertEquals(-56, shop.x());
        assertEquals(Position.OVERWORLD, shop.world());
        assertEquals(2, shop.items().size());
        MapArtIndex.Item garden = shop.items().get(1);
        assertEquals("BUNDLE", garden.type());
        assertEquals("Garden", garden.name());
        assertEquals(4, garden.pictures().size());
        assertNull(garden.pictures().get(1));
        assertTrue(index.inGallery("754c159b5fdda4c0c54aaac33846db852cf544e1c9b35c6868172434556e42db"));
        assertTrue(index.inGallery(SUNSET));
        assertEquals(2, index.gallery().size());
        assertFalse(index.inGallery("0".repeat(64)));
    }

    @Test
    void listsAPictureForItsItemAndSlot() {
        MapArtIndex index = MapArtIndex.parse(example());

        assertTrue(index.lists(Link.map(SHOP, "Sunset", Link.Source.NAME), SUNSET));
        assertFalse(index.lists(Link.map(SHOP, "Sunrise", Link.Source.NAME), SUNSET));
        assertFalse(index.lists(Link.map(SHOP, "Sunset", Link.Source.NAME), "0".repeat(64)));
        assertFalse(
                index.lists(Link.map(new Position(-56, 66, 55, Position.NETHER), "Sunset", Link.Source.NAME), SUNSET));
        assertTrue(index.lists(Link.bundle(SHOP, Link.BUNDLE, "Garden", 0, 4, Link.Source.TRADE), SUNSET));
        assertFalse(index.lists(Link.bundle(SHOP, Link.BUNDLE, "Garden", 1, 4, Link.Source.TRADE), SUNSET));
        assertFalse(index.lists(Link.bundle(SHOP, Link.BUNDLE, "Garden", 9, 10, Link.Source.TRADE), SUNSET));
        assertTrue(index.lists(Link.bundle(SHOP, Link.BUNDLE, "Garden", null, null, Link.Source.HAND), SUNSET));
        assertFalse(index.lists(Link.bundle(SHOP, "RED_BUNDLE", "Garden", 0, 4, Link.Source.TRADE), SUNSET));
    }

    @Test
    void skipsWhatItCannotReadAndRefusesAnotherVersion() {
        MapArtIndex index = MapArtIndex.parse("""
                {"v":1,"new":1,"shops":[
                  {"x":1,"y":2,"z":3,"world":"overworld","items":[
                    {"type":"FILLED_MAP","pictures":["a"]},{"name":"broken"}]},
                  {"x":"nowhere"}],
                 "gallery":[{"hash":"b","name":""},{"name":"no hash"},"c",{"hash":{}}]}
                """);

        assertEquals(1, index.shops().size());
        assertEquals("", index.shops().getFirst().items().getFirst().name());
        assertEquals(1, index.shops().getFirst().items().size());
        assertEquals(Set.of("b"), index.gallery());
        assertTrue(MapArtIndex.parse("{\"v\":1}").gallery().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> MapArtIndex.parse("{\"v\":2,\"shops\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> MapArtIndex.parse("<html>"));
    }
}
