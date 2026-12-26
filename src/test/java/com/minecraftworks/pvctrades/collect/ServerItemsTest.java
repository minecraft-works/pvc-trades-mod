package com.minecraftworks.pvctrades.collect;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ServerItemsTest {
    private static final String POOP_LORE = "§5Pray to our only lord N§5§ke§5rchius";

    @Test
    void loreAGlintOrALevelAboveTheGamesMakeAnItemTheServers() {
        assertTrue(ServerItems.isServerItem("BROWN_DYE", List.of(POOP_LORE), Map.of()));
        assertTrue(ServerItems.isServerItem("PAPER", List.of(), Map.of("minecraft:infinity", 1)));
        assertTrue(ServerItems.isServerItem("NETHERITE_SWORD", List.of(), Map.of("minecraft:sharpness", 10)));
        // A plain book is enchanted as an enchanted book: Efficiency on a book is a certificate's glint
        assertTrue(ServerItems.isServerItem("BOOK", List.of(), Map.of("efficiency", 1)));
    }

    @Test
    void aPlainOrRenamedItemRealEnchantmentsBlankLoreBoxesAndMapsAreNot() {
        assertFalse(ServerItems.isServerItem("BROWN_DYE", List.of(), Map.of()));
        assertFalse(ServerItems.isServerItem("DIAMOND_SWORD", List.of(), Map.of("minecraft:sharpness", 5)));
        assertFalse(ServerItems.isServerItem("DIRT", List.of("§r", " "), Map.of()));
        assertFalse(ServerItems.isServerItem("RED_SHULKER_BOX", List.of(POOP_LORE), Map.of()));
        assertFalse(ServerItems.isServerItem("FILLED_MAP", List.of(POOP_LORE), Map.of()));
    }

    @Test
    void aTypeRareByNatureIsTheServersPlainAsItIs() {
        assertTrue(ServerItems.isServerItem("DRAGON_EGG", List.of(), Map.of()));
        assertTrue(ServerItems.isRareType("dragon_egg"));
        assertFalse(ServerItems.isRareType("EGG"));
    }

    @Test
    void aPotionWithCustomEffectsIsTheServers() {
        List<SeenItem.PotionEffect> effects = List.of(new SeenItem.PotionEffect("minecraft:haste", 0, 60));
        assertTrue(ServerItems.isServerItem("LINGERING_POTION", List.of(), Map.of(), effects));
        assertTrue(ServerItems.isPotionType("splash_potion"));
        assertFalse(ServerItems.isPotionType("TIPPED_ARROW"));
        assertFalse(ServerItems.isServerItem("POTION", List.of(), Map.of(), List.of()));
        assertFalse(ServerItems.isServerItem("STICK", List.of(), Map.of(), effects));
    }
}
