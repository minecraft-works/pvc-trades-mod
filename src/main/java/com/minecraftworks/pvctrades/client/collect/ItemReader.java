package com.minecraftworks.pvctrades.client.collect;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import com.minecraftworks.pvctrades.collect.LegacyText;
import com.minecraftworks.pvctrades.collect.SeenItem;
import com.minecraftworks.pvctrades.collect.ServerItems;
import com.minecraftworks.pvctrades.report.ShopReport;

/**
 * Reads a stack as the shop feed writes it, for the website's Collectables page: its type, custom name as plain text,
 * lore with the game's {@code §} codes, and enchantments (an enchanted book's stored ones). Only the server's items
 * ({@link SeenItem#isServerItem}); a plain stack is passed over before anything is copied, as most are, unless its type
 * is rare by nature ({@link ServerItems#RARE_TYPES}).
 */
public final class ItemReader {
    private ItemReader() {}

    /** The stack as a collectable; {@code null} for an empty or plain one, or one the server didn't make. */
    public static @Nullable SeenItem read(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        ItemLore lore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        ItemEnchantments enchantments = stack.getEnchantments();
        ItemEnchantments stored = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        String type = ShopReport.itemType(stack.typeHolder().getRegisteredName());
        PotionContents potion = ServerItems.isPotionType(type)
                ? stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY)
                : PotionContents.EMPTY;
        List<SeenItem.PotionEffect> effects = readEffects(potion);
        if (lore.lines().isEmpty()
                && enchantments.isEmpty()
                && stored.isEmpty()
                && effects.isEmpty()
                && !ServerItems.isRareType(type)) {
            return null;
        }
        Map<String, Integer> enchant = new LinkedHashMap<>();
        for (ItemEnchantments list : List.of(enchantments, stored)) {
            for (var entry : list.entrySet()) {
                enchant.put(entry.getKey().getRegisteredName(), entry.getIntValue());
            }
        }
        Integer color = effects.isEmpty() ? null : potion.getColor() & 0xFF_FF_FF;
        Component custom = stack.getCustomName();
        SeenItem item = new SeenItem(
                type,
                custom == null ? "" : custom.getString(),
                lore.lines().stream().map(ItemReader::legacy).toList(),
                enchant,
                effects,
                color);
        return item.isServerItem() ? item : null;
    }

    private static List<SeenItem.PotionEffect> readEffects(PotionContents contents) {
        List<MobEffectInstance> custom = contents.customEffects();
        if (custom.isEmpty()) {
            return List.of();
        }
        List<SeenItem.PotionEffect> effects = new ArrayList<>(custom.size());
        for (MobEffectInstance effect : custom) {
            effects.add(new SeenItem.PotionEffect(
                    effect.getEffect().getRegisteredName(), effect.getAmplifier(), effect.getDuration()));
        }
        return effects;
    }

    /** A line of lore as legacy text: each run's {@code §} codes, then its text. */
    static String legacy(Component line) {
        List<String> runs = new ArrayList<>();
        Optional<?> _ = line.visit(
                (style, text) -> {
                    runs.add(LegacyText.codes(color(style), flags(style)) + text);
                    return Optional.empty();
                },
                Style.EMPTY);
        return String.join("", runs);
    }

    private static @Nullable String color(Style style) {
        TextColor color = style.getColor();
        return color == null ? null : color.serialize();
    }

    private static LegacyText.Flags flags(Style style) {
        return new LegacyText.Flags(
                style.isBold(), style.isItalic(), style.isUnderlined(), style.isStrikethrough(), style.isObfuscated());
    }
}
