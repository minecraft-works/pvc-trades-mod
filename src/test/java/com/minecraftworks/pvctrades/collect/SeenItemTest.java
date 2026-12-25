package com.minecraftworks.pvctrades.collect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.mapart.MapPlace;

class SeenItemTest {
    private static final String POOP_LORE = "§5Pray to our only lord N§5§ke§5rchius";

    @Test
    void itIsSentAsTheFeedWritesItWithItsPlaceWhenItHangs() {
        SeenItem item = new SeenItem(
                "BROWN_DYE",
                "Nerchius Poop",
                List.of(POOP_LORE),
                Map.of("minecraft:vanishing_curse", 1, "minecraft:a", 300));
        assertEquals(
                "{\"type\":\"BROWN_DYE\",\"name\":\"Nerchius Poop\",\"lore\":[\"" + POOP_LORE + "\"],"
                        + "\"enchant\":{\"minecraft:a\":255,\"minecraft:vanishing_curse\":1},"
                        + "\"seen\":{\"x\":812,\"y\":70,\"z\":-1204,\"world\":\"overworld\"}}",
                item.toJson(new MapPlace(812, 70, -1204, "overworld")).toString());
        assertFalse(item.toJson(null).has("seen"));
    }

    @Test
    void longNamesAndLoreAreCutToWhatTheWorkerTakes() {
        SeenItem item =
                new SeenItem("PAPER", "N".repeat(200), java.util.Collections.nCopies(20, "L".repeat(300)), Map.of());
        assertEquals(SeenItem.MAX_NAME_CHARS, item.name().length());
        assertEquals(SeenItem.MAX_LORE_LINES, item.lore().size());
        assertEquals(SeenItem.MAX_LORE_CHARS, item.lore().getFirst().length());
        // The same item whatever order its enchantments came in
        assertEquals(
                new SeenItem("PAPER", "", List.of(), Map.of("b", 1, "a", 2)),
                new SeenItem("PAPER", "", List.of(), new java.util.TreeMap<>(Map.of("a", 2, "b", 1))));
    }
}
