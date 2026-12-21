package com.minecraftworks.pvctrades.collect;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.mapart.MapPlace;

/**
 * An item the player saw, as the shop feed would write it: one collectable per type, name, lore and enchantments.
 *
 * @param type e.g. {@code BROWN_DYE}
 * @param name its custom name as plain text, empty for none
 * @param lore its lines with the game's {@code §} codes, at most {@link #MAX_LORE_LINES} of {@link #MAX_LORE_CHARS}
 * @param enchant levels by enchantment id with its namespace (an enchanted book's stored ones), in id order
 */
public record SeenItem(String type, String name, List<String> lore, Map<String, Integer> enchant) {
    /** Most lore lines sent. */
    public static final int MAX_LORE_LINES = 16;
    /** Longest lore line sent, its codes included. */
    public static final int MAX_LORE_CHARS = 256;
    /** Longest name sent. */
    public static final int MAX_NAME_CHARS = 128;

    private static final int MAX_LEVEL = 255;

    public SeenItem {
        name = cut(name, MAX_NAME_CHARS);
        lore = lore.stream()
                .limit(MAX_LORE_LINES)
                .map(line -> cut(line, MAX_LORE_CHARS))
                .toList();
        TreeMap<String, Integer> levels = new TreeMap<>();
        enchant.forEach((id, level) -> levels.put(id, Math.clamp(level, 1, MAX_LEVEL)));
        enchant = Collections.unmodifiableSortedMap(levels);
    }

    /** Whether the server made it ({@link ServerItems}): only those are sent. */
    public boolean isServerItem() {
        return ServerItems.isServerItem(type, lore, enchant);
    }

    /**
     * An item of {@code POST /collectables}: {@code { type, name, lore, enchant, seen? }}.
     *
     * @param seen the item frame or display it hangs in; {@code null} for one carried, kept or offered
     */
    public JsonObject toJson(@Nullable MapPlace seen) {
        JsonObject json = new JsonObject();
        json.addProperty("type", type);
        json.addProperty("name", name);
        JsonArray lines = new JsonArray();
        lore.forEach(lines::add);
        json.add("lore", lines);
        JsonObject levels = new JsonObject();
        enchant.forEach(levels::addProperty);
        json.add("enchant", levels);
        if (seen != null) {
            json.add("seen", seen.toJson());
        }
        return json;
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
