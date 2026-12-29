package com.minecraftworks.pvctrades.bookmark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;

class BookmarkTest {
    @Test
    void readsAndRoundTripsTheContractExample() {
        JsonObject example = Examples.json("value-bookmarks");
        Bookmark bm = Bookmark.read(example.get("k").getAsString(), example.get("v"));
        assertNotNull(bm);
        assertEquals("bm_a1b2c3d4e5f6", bm.id());
        assertEquals(120, bm.x());
        assertEquals(64, bm.y());
        assertEquals(-340, bm.z());
        assertEquals("overworld", bm.world());
        assertEquals("Iron farm", bm.label());
        assertEquals("#38f2a8", bm.color());
        assertEquals(0xFF38F2A8, bm.argb());
        assertFalse(bm.disabled());
        assertEquals(new Bookmark.Linked(15, 128, -43, "the_nether"), bm.linked());

        Bookmark.Point overworld = bm.coordsInWorld("overworld");
        assertNotNull(overworld);
        assertEquals(new Bookmark.Point(120, 64, -340, "overworld", false), overworld);
        Bookmark.Point nether = bm.coordsInWorld("the_nether");
        assertNotNull(nether);
        assertEquals(new Bookmark.Point(15, 128, -43, "the_nether", true), nether);
        assertNull(bm.coordsInWorld("the_end"));

        JsonObject serialized = bm.toJson();
        Contracts.assertValid("sync-value-bookmarks", serialized);
        assertEquals(example.get("v"), serialized);
    }

    @Test
    void fallsBackToCoordinatesWhenUnlabelledAndSerializesDisabled() {
        Bookmark bm = new Bookmark("bm_1", 10, 70, -20, "the_nether", "", "#ff55aa", 5, true);
        assertEquals("10, 70, -20", bm.displayLabel());
        JsonObject json = bm.toJson();
        assertFalse(json.has("label"));
        assertTrue(json.get("disabled").getAsBoolean());
        Contracts.assertValid("sync-value-bookmarks", json);
        Bookmark parsed = Bookmark.read("bm_1", json);
        assertEquals(bm, parsed);
    }

    @Test
    void rejectsInvalidEntries() {
        assertNull(Bookmark.read("", new JsonObject()));
        assertNull(Bookmark.read("bm_1", new JsonPrimitive("bad")));

        JsonObject badY = new Bookmark("bm_1", 0, 64, 0, "overworld", "", "#ff55aa", 1, false).toJson();
        badY.addProperty("y", 400);
        assertNull(Bookmark.read("bm_1", badY));

        JsonObject badColor = new Bookmark("bm_1", 0, 64, 0, "overworld", "", "#ff55aa", 1, false).toJson();
        badColor.addProperty("color", "red");
        assertNull(Bookmark.read("bm_1", badColor));
    }

    @Test
    void measuresNearDistanceAt128Blocks() {
        Bookmark bm = new Bookmark("bm_1", 100, 64, 0, "overworld", "Near", "#38f2a8", 1, false);
        assertTrue(bm.isNear(0.5, 0.5));
        assertFalse(bm.isNear(-30.0, 0.5));
    }
}
