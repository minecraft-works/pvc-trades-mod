package com.minecraftworks.pvctrades;

import java.util.Objects;
import java.util.function.Consumer;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import com.minecraftworks.pvctrades.marker.PanelPosition;

/**
 * The mod's settings, in the game's own options style: opened from Mod Menu or with
 * {@code /pvctrades settings}. Changes apply at once and are saved when it closes.
 */
final class SettingsScreen extends OptionsSubScreen {
    private static final String KEY = "pvctrades.options.";

    private final ModConfig config;
    private final SyncController controller;

    // Without a parent (opened by command) closing returns to the game: setScreen(null), as the game closes screens
    @SuppressWarnings("NullAway")
    SettingsScreen(@Nullable Screen parent, ModConfig config, SyncController controller) {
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
                place("panelX", config.panelX, value -> config.panelX = value),
                place("panelY", config.panelY, value -> config.panelY = value),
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
                        value -> config.dealsDistance = value));
        list.addHeader(Component.translatable(KEY + "testing"));
        list.addSmall(OptionInstance.createBoolean(
                KEY + "singleplayer",
                OptionInstance.cachedConstantTooltip(Component.translatable(KEY + "singleplayer.tooltip")),
                config.singleplayer,
                controller::setSingleplayer));
    }

    @Override
    public void removed() {
        super.removed();
        config.save();
    }

    /**
     * A slider for the panel's place from one edge (0%) to the other (100%): the ends and the
     * middle by name ({@code .start}, {@code .middle}, {@code .end}), the rest in percent.
     */
    private static OptionInstance<Integer> place(String name, int value, Consumer<Integer> set) {
        return new OptionInstance<>(
                KEY + name,
                OptionInstance.noTooltip(),
                (caption, percent) -> Options.genericValueLabel(caption, placeLabel(name, percent)),
                new OptionInstance.IntRange(0, PanelPosition.MAX),
                value,
                set);
    }

    private static Component placeLabel(String name, int percent) {
        if (percent == 0) {
            return Component.translatable(KEY + name + ".start");
        }
        if (percent == PanelPosition.MAX) {
            return Component.translatable(KEY + name + ".end");
        }
        return percent == PanelPosition.MAX / 2
                ? Component.translatable(KEY + name + ".middle")
                : Component.literal(percent + "%");
    }

    /** A slider from {@link ModConfig#MIN_SCALE} to {@link ModConfig#MAX_SCALE} percent. */
    private static OptionInstance<Integer> percent(String name, int value, Consumer<Integer> set) {
        return new OptionInstance<>(
                KEY + name,
                OptionInstance.noTooltip(),
                (caption, percent) -> Options.genericValueLabel(caption, Component.literal(percent + "%")),
                new OptionInstance.IntRange(ModConfig.MIN_SCALE, ModConfig.MAX_SCALE),
                value,
                set);
    }
}
