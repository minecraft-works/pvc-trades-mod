package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.function.Consumer;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;

class PictureTest {
    private static final Picture.Seen FRAME = new Picture.Seen(Picture.Kind.FRAME, 1, 70, 2, Position.OVERWORLD);
    private static final Link LINK = Link.map(new Position(5, 64, 5, Position.OVERWORLD), "Shelf", Link.Source.TRADE);

    @Test
    void itsJsonIsTheSameUntilItChangesAndAlwaysWhatItIs() {
        Picture picture = new Picture("a".repeat(64), FRAME, 1_000);
        picture.addMapId(7);
        List<Consumer<Picture>> changes = List.of(
                p -> p.setName("Shelf"),
                p -> p.addMapId(8),
                p -> p.removeMapId(8),
                p -> p.setSeen(new Picture.Seen(Picture.Kind.TRADE, 3, 70, 4, Position.NETHER)),
                p -> p.setLastSeen(90_000),
                p -> p.setUnlocked(true),
                p -> p.setLink(LINK),
                p -> p.sent(LINK, true, 95_000),
                p -> p.markOnSite(true, true),
                p -> p.reported(new MapPlace(1, 70, 2, Position.OVERWORLD)));
        for (Consumer<Picture> change : changes) {
            JsonObject before = picture.toJson();
            assertSame(before, picture.toJson());

            change.accept(picture);

            JsonObject after = picture.toJson();
            assertNotSame(before, after);
            Picture read = Picture.fromJson(after);
            assertEquals(after, read == null ? null : read.toJson());
        }
        assertEquals("Shelf", picture.toJson().get("name").getAsString());
        assertEquals("on_site", picture.toJson().get("state").getAsString());
    }
}
