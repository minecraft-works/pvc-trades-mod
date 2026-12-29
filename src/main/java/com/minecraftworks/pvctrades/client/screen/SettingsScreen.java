package com.minecraftworks.pvctrades.client.screen;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.marker.PanelPosition;

/**
 * The mod's settings, in the game's own options style: opened from Mod Menu or with
 * {@code /pvctrades settings}. Changes apply at once and are saved when it closes.
 */
public final class SettingsScreen extends OptionsSubScreen {
    private static final String KEY = "pvctrades.options.";
    private static final String ACROSS = "across";
    private static final String DOWN = "down";

    private final ModConfig config;
    private final SyncController controller;

    // Without a parent (opened by command) closing returns to the game: setScreen(null), as the game closes screens
    @SuppressWarnings("NullAway")
    public SettingsScreen(@Nullable Screen parent, ModConfig config, SyncController controller) {
        super(parent, Minecraft.getInstance().options, Component.translatable(KEY + "title"));
        this.config = config;
        this.controller = controller;
    }

    @Override
    protected void addOptions() {
        // Created by OptionsSubScreen just before it calls this
        OptionsList list = Objects.requireNonNull(this.list);
        list.addHeader(Component.translatable(KEY + "route"));
        list.addSmall(
                OptionInstance.createBoolean(KEY + "panel", config.hud, value -> config.hud = value),
                percent("panelScale", config.panelScale, value -> config.panelScale = value),
                place("panelX", ACROSS, config.panelX, value -> config.panelX = value),
                place("panelY", DOWN, config.panelY, value -> config.panelY = value),
                percent("markerScale", config.markerScale, value -> config.markerScale = value));
        list.addHeader(Component.translatable(KEY + "shops"));
        list.addSmall(
                OptionInstance.createBoolean(KEY + "deals", config.deals, value -> config.deals = value),
                new OptionInstance<>(
                        KEY + "dealsDistance",
                        OptionInstance.cachedConstantTooltip(Component.translatable(KEY + "dealsDistance.tooltip")),
                        (caption, value) ->
                                Options.genericValueLabel(caption, Component.translatable(KEY + "blocks", value)),
                        new OptionInstance.IntRange(ModConfig.MIN_DEALS_DISTANCE, ModConfig.MAX_DEALS_DISTANCE),
                        config.dealsDistance,
                        value -> config.dealsDistance = value),
                OptionInstance.createBoolean(
                        KEY + "dealsFixed",
                        OptionInstance.cachedConstantTooltip(Component.translatable(KEY + "dealsFixed.tooltip")),
                        // The cycle button adds the caption itself: only the value's label here
                        (caption, fixed) -> Component.translatable(KEY + (fixed ? "dealsFixed.on" : "dealsFixed.off")),
                        config.dealsFixed,
                        value -> config.dealsFixed = value),
                place("dealsX", ACROSS, config.dealsX, value -> config.dealsX = value),
                place("dealsY", DOWN, config.dealsY, value -> config.dealsY = value));
        addAdminShops(list);
        list.addHeader(Component.translatable(KEY + "mapArt"));
        list.addSmall(
                OptionInstance.createBoolean(
                        KEY + "mapArtNotice",
                        OptionInstance.cachedConstantTooltip(Component.translatable(KEY + "mapArtNotice.tooltip")),
                        config.mapArtNotice,
                        value -> config.mapArtNotice = value),
                OptionInstance.createBoolean(
                        KEY + "mapArtHud",
                        OptionInstance.cachedConstantTooltip(Component.translatable(KEY + "mapArtHud.tooltip")),
                        config.mapArtHud,
                        value -> config.mapArtHud = value));
        list.addHeader(Component.translatable(KEY + "bookmarks"));
        list.addSmall(
                toggle("bookmarksShow", config.bookmarks, value -> config.bookmarks = value),
                toggle("bookmarkFarLabels", config.bookmarkFarLabels, value -> config.bookmarkFarLabels = value));
        list.addHeader(Component.translatable(KEY + "testing"));
        list.addSmall(OptionInstance.createBoolean(
                KEY + "singleplayer",
                OptionInstance.cachedConstantTooltip(Component.translatable(KEY + "singleplayer.tooltip")),
                config.singleplayer,
                controller::setSingleplayer));
    }

    /** The admin shops' markers: all on or off, and each kind (black, grey, striped) on or off with its distance. */
    private void addAdminShops(OptionsList list) {
        list.addHeader(Component.translatable(KEY + "adminShops.header"));
        list.addSmall(
                toggle("adminShops", config.adminShops, value -> config.adminShops = value),
                toggle("unknownShops", config.unknownShops, value -> config.unknownShops = value),
                toggle("adminTrades", config.adminTrades, value -> config.adminTrades = value),
                adminDistance("adminTradesDistance", config.adminTradesDistance, v -> config.adminTradesDistance = v),
                toggle("adminEmpty", config.adminEmpty, value -> config.adminEmpty = value),
                adminDistance("adminEmptyDistance", config.adminEmptyDistance, v -> config.adminEmptyDistance = v),
                toggle("adminSpotted", config.adminSpotted, value -> config.adminSpotted = value),
                adminDistance(
                        "adminSpottedDistance", config.adminSpottedDistance, v -> config.adminSpottedDistance = v));
    }

    /** An on/off button with its tooltip ({@code <name>.tooltip}). */
    private static OptionInstance<Boolean> toggle(
            String name, boolean value, OptionInstance.ValueUpdateListener<Boolean> set) {
        return OptionInstance.createBoolean(
                KEY + name,
                OptionInstance.cachedConstantTooltip(Component.translatable(KEY + name + ".tooltip")),
                value,
                set);
    }

    /** A slider for how near admin shops of a kind are marked, in blocks. */
    private static OptionInstance<Integer> adminDistance(
            String name, int value, OptionInstance.ValueUpdateListener<Integer> set) {
        return new OptionInstance<>(
                KEY + name,
                OptionInstance.cachedConstantTooltip(Component.translatable(KEY + "adminDistance.tooltip")),
                (caption, blocks) -> Options.genericValueLabel(caption, Component.translatable(KEY + "blocks", blocks)),
                new OptionInstance.IntRange(ModConfig.MIN_ADMIN_DISTANCE, ModConfig.MAX_ADMIN_DISTANCE),
                value,
                set);
    }

    @Override
    public void removed() {
        super.removed();
        config.save();
    }

    /**
     * A slider for a box's place from one edge (0%) to the other (100%): the ends and the middle by
     * name ({@code across.start}, {@code across.middle}, {@code across.end}; the same for {@code down}),
     * the rest in percent.
     */
    private static OptionInstance<Integer> place(
            String name, String axis, int value, OptionInstance.ValueUpdateListener<Integer> set) {
        return new OptionInstance<>(
                KEY + name,
                OptionInstance.noTooltip(),
                (caption, percent) -> Options.genericValueLabel(caption, placeLabel(axis, percent)),
                new OptionInstance.IntRange(0, PanelPosition.MAX),
                value,
                set);
    }

    private static Component placeLabel(String axis, int percent) {
        if (percent == 0) {
            return Component.translatable(KEY + axis + ".start");
        }
        if (percent == PanelPosition.MAX) {
            return Component.translatable(KEY + axis + ".end");
        }
        return percent == PanelPosition.MAX / 2
                ? Component.translatable(KEY + axis + ".middle")
                : Component.literal(percent + "%");
    }

    /** A slider from {@link ModConfig#MIN_SCALE} to {@link ModConfig#MAX_SCALE} percent. */
    private static OptionInstance<Integer> percent(
            String name, int value, OptionInstance.ValueUpdateListener<Integer> set) {
        return new OptionInstance<>(
                KEY + name,
                OptionInstance.noTooltip(),
                (caption, percent) -> Options.genericValueLabel(caption, Component.literal(percent + "%")),
                new OptionInstance.IntRange(ModConfig.MIN_SCALE, ModConfig.MAX_SCALE),
                value,
                set);
    }
}
