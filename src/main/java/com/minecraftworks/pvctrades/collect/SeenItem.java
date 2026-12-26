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
 * An item the player saw, as the shop feed would write it: one collectable per type, name, lore, enchantments and
 * custom potion effects.
 *
 * @param type e.g. {@code BROWN_DYE}
 * @param name its custom name as plain text, empty for none
 * @param lore its lines with the game's {@code §} codes, at most {@link #MAX_LORE_LINES} of {@link #MAX_LORE_CHARS}
 * @param enchant levels by enchantment id with its namespace (an enchanted book's stored ones), in id order
 * @param effects custom potion effects (vote potions), at most {@link #MAX_EFFECTS}
 * @param color potion liquid 24-bit RGB colour (0x000000–0xFFFFFF), or {@code null}
 */
public record SeenItem(
        String type,
        String name,
        List<String> lore,
        Map<String, Integer> enchant,
        List<PotionEffect> effects,
        @Nullable Integer color) {
    /** Most lore lines sent. */
    public static final int MAX_LORE_LINES = 16;
    /** Longest lore line sent, its codes included. */
    public static final int MAX_LORE_CHARS = 256;
    /** Longest name sent. */
    public static final int MAX_NAME_CHARS = 128;
    /** Most custom potion effects sent. */
    public static final int MAX_EFFECTS = 16;

    private static final int MAX_LEVEL = 255;
    private static final int MAX_DURATION = 72_000_000;
    private static final int RGB_MASK = 0xFF_FF_FF;

    /**
     * A custom potion effect ({@code potion_contents.custom_effects}).
     *
     * @param id effect id with its namespace, e.g. {@code minecraft:haste}
     * @param amplifier 0 is level I, 1 is II, 252 is 253
     * @param duration duration in ticks (20 ticks = 1 s; -1 = infinite)
     */
    public record PotionEffect(String id, int amplifier, int duration) {
        public PotionEffect {
            amplifier = Math.clamp(amplifier, 0, MAX_LEVEL);
            duration = Math.clamp(duration, -1, MAX_DURATION);
        }

        /** One effect of {@code effects}: {@code { id, amplifier, duration }}. */
        public JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("id", id);
            json.addProperty("amplifier", amplifier);
            json.addProperty("duration", duration);
            return json;
        }
    }

    public SeenItem {
        name = cut(name, MAX_NAME_CHARS);
        lore = lore.stream()
                .limit(MAX_LORE_LINES)
                .map(line -> cut(line, MAX_LORE_CHARS))
                .toList();
        TreeMap<String, Integer> levels = new TreeMap<>();
        enchant.forEach((id, level) -> levels.put(id, Math.clamp(level, 1, MAX_LEVEL)));
        enchant = Collections.unmodifiableSortedMap(levels);
        effects = effects.stream().limit(MAX_EFFECTS).toList();
        color = color == null ? null : color & RGB_MASK;
    }

    /** An item without custom potion effects or colour. */
    public SeenItem(String type, String name, List<String> lore, Map<String, Integer> enchant) {
        this(type, name, lore, enchant, List.of(), null);
    }

    /** An item with custom potion effects and no explicit colour. */
    public SeenItem(
            String type, String name, List<String> lore, Map<String, Integer> enchant, List<PotionEffect> effects) {
        this(type, name, lore, enchant, effects, null);
    }

    /** Whether the server made it ({@link ServerItems}): only those are sent. */
    public boolean isServerItem() {
        return ServerItems.isServerItem(type, lore, enchant, effects);
    }

    /**
     * An item of {@code POST /collectables}: {@code { type, name, lore, enchant, effects?, seen? }}.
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
        if (!effects.isEmpty()) {
            JsonArray customEffects = new JsonArray();
            effects.forEach(effect -> customEffects.add(effect.toJson()));
            json.add("effects", customEffects);
        }
        if (color != null) {
            json.addProperty("color", color);
        }
        if (seen != null) {
            json.add("seen", seen.toJson());
        }
        return json;
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }
}
