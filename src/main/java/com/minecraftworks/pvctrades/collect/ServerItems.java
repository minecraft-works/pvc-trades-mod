package com.minecraftworks.pvctrades.collect;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What makes an item the server's, as the website decides it ({@code SERVER_ITEM_RULES} in the web's
 * {@code docs/contracts/constants.json}): a vanilla client can only rename an item, so lore, an enchantment on an item
 * that can't carry one (a glint), or a level above the game's highest is the server's doing. A few types are rare by
 * nature, plain as they are ({@link #RARE_TYPES}: one dragon egg a world). Shulker boxes, bundles, maps and written books
 * never are. Types are as the shop feed writes them ({@code NETHERITE_HELMET}).
 */
public final class ServerItems {
    /** The game's highest level of each enchantment, without the {@code minecraft:} namespace. */
    public static final Map<String, Integer> MAX_LEVELS = Map.ofEntries(
            Map.entry("aqua_affinity", 1),
            Map.entry("bane_of_arthropods", 5),
            Map.entry("binding_curse", 1),
            Map.entry("blast_protection", 4),
            Map.entry("breach", 4),
            Map.entry("channeling", 1),
            Map.entry("density", 5),
            Map.entry("depth_strider", 3),
            Map.entry("efficiency", 5),
            Map.entry("feather_falling", 4),
            Map.entry("fire_aspect", 2),
            Map.entry("fire_protection", 4),
            Map.entry("flame", 1),
            Map.entry("fortune", 3),
            Map.entry("frost_walker", 2),
            Map.entry("impaling", 5),
            Map.entry("infinity", 1),
            Map.entry("knockback", 2),
            Map.entry("looting", 3),
            Map.entry("loyalty", 3),
            Map.entry("luck_of_the_sea", 3),
            Map.entry("lunge", 3),
            Map.entry("lure", 3),
            Map.entry("mending", 1),
            Map.entry("multishot", 1),
            Map.entry("piercing", 4),
            Map.entry("power", 5),
            Map.entry("projectile_protection", 4),
            Map.entry("protection", 4),
            Map.entry("punch", 2),
            Map.entry("quick_charge", 3),
            Map.entry("respiration", 3),
            Map.entry("riptide", 3),
            Map.entry("sharpness", 5),
            Map.entry("silk_touch", 1),
            Map.entry("smite", 5),
            Map.entry("soul_speed", 3),
            Map.entry("sweeping_edge", 3),
            Map.entry("swift_sneak", 3),
            Map.entry("thorns", 3),
            Map.entry("unbreaking", 3),
            Map.entry("vanishing_curse", 1),
            Map.entry("wind_burst", 3));

    /** Gear, what a player wears or wields: these types, and types ending so. */
    public static final List<String> GEAR_TYPES =
            List.of("BOW", "CROSSBOW", "TRIDENT", "MACE", "FISHING_ROD", "SHEARS", "ELYTRA", "SHIELD");

    public static final List<String> GEAR_ENDINGS = List.of(
            "_SWORD", "_AXE", "_PICKAXE", "_SHOVEL", "_HOE", "_SPEAR", "_HELMET", "_CHESTPLATE", "_LEGGINGS", "_BOOTS");

    /** Besides gear, what can carry enchantments in the game. */
    public static final List<String> ENCHANTABLE_TYPES = List.of(
            "FLINT_AND_STEEL",
            "BRUSH",
            "ENCHANTED_BOOK",
            "CARVED_PUMPKIN",
            "WOLF_ARMOR",
            "COMPASS",
            "RECOVERY_COMPASS");

    public static final List<String> ENCHANTABLE_ENDINGS = List.of("_HORSE_ARMOR", "_ON_A_STICK", "_HEAD", "_SKULL");

    /** Rare by nature, plain as they are: one a world; also reported where one is placed as a block. */
    public static final List<String> RARE_TYPES = List.of("DRAGON_EGG");

    /** Potions that can carry custom effects ({@code potion_contents.custom_effects}, e.g. vote potions). */
    public static final List<String> POTION_TYPES = List.of("POTION", "SPLASH_POTION", "LINGERING_POTION");

    /** Never the server's: what holds other items, and what has a page of its own (map art). */
    public static final List<String> LEFT_OUT_TYPES = List.of("FILLED_MAP", "WRITTEN_BOOK");

    public static final List<String> LEFT_OUT_ENDINGS = List.of("SHULKER_BOX", "BUNDLE");

    private static final Pattern FORMAT_CODE = Pattern.compile("§[0-9a-fk-orx]", Pattern.CASE_INSENSITIVE);
    private static final String NAMESPACE = "minecraft:";

    private ServerItems() {}

    /**
     * Whether an item is the server's.
     *
     * @param type as the feed writes it
     * @param lore its lines, with the game's {@code §} codes
     * @param enchant levels by enchantment, keyed with or without {@code minecraft:}
     */
    public static boolean isServerItem(String type, List<String> lore, Map<String, Integer> enchant) {
        return isServerItem(type, lore, enchant, List.of());
    }

    /**
     * Whether an item is the server's.
     *
     * @param type as the feed writes it
     * @param lore its lines, with the game's {@code §} codes
     * @param enchant levels by enchantment, keyed with or without {@code minecraft:}
     * @param effects custom potion effects (vanilla brewed potions have none)
     */
    public static boolean isServerItem(
            String type, List<String> lore, Map<String, Integer> enchant, List<SeenItem.PotionEffect> effects) {
        String upper = type.toUpperCase(Locale.ROOT);
        if (isOf(upper, LEFT_OUT_TYPES, LEFT_OUT_ENDINGS)) {
            return false;
        }
        boolean hasLore = lore.stream()
                .anyMatch(line -> !FORMAT_CODE.matcher(line).replaceAll("").isBlank());
        boolean enchantable =
                isOf(upper, GEAR_TYPES, GEAR_ENDINGS) || isOf(upper, ENCHANTABLE_TYPES, ENCHANTABLE_ENDINGS);
        return hasLore
                || (!enchant.isEmpty() && !enchantable)
                || overMax(enchant)
                || RARE_TYPES.contains(upper)
                || (POTION_TYPES.contains(upper) && !effects.isEmpty());
    }

    /** Whether a type is rare by nature ({@link #RARE_TYPES}), as the feed writes it. */
    public static boolean isRareType(String type) {
        return RARE_TYPES.contains(type.toUpperCase(Locale.ROOT));
    }

    /** Whether a type is a potion that can carry custom potion effects ({@link #POTION_TYPES}). */
    public static boolean isPotionType(String type) {
        return POTION_TYPES.contains(type.toUpperCase(Locale.ROOT));
    }

    private static boolean overMax(Map<String, Integer> enchant) {
        for (Map.Entry<String, Integer> entry : enchant.entrySet()) {
            String id = entry.getKey().startsWith(NAMESPACE)
                    ? entry.getKey().substring(NAMESPACE.length())
                    : entry.getKey();
            Integer max = MAX_LEVELS.get(id);
            if (max != null && entry.getValue() > max) {
                return true;
            }
        }
        return false;
    }

    private static boolean isOf(String type, List<String> types, List<String> endings) {
        return types.contains(type) || endings.stream().anyMatch(type::endsWith);
    }
}
