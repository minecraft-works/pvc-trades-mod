package com.minecraftworks.pvctrades.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.world.effect.MobEffectInstance;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.client.mapart.MapArtController;

/**
 * "Map art: +3 found" top right under the effect icons, for a few seconds after the scans saved new map art, so the
 * player knows they can move on (sending goes on by itself). One shadowed line that fades out; hidden with F1, the
 * debug screen and any open screen; moved below the route panel when that is there. Nothing is made per frame but
 * the line's width when its text changes.
 */
public final class MapArtHud implements HudElement {
    private static final int MARGIN = 4;
    /** The effect icons' rows (good, then bad), as the game draws them top right. */
    private static final int EFFECT_ROW = 25;
    /** Below this the faded line isn't drawn (the font draws nearly transparent text opaque). */
    private static final float MIN_OPACITY = 0.05f;

    private final MapArtController mapArt;
    private final ModConfig config;
    private final RouteHud panel;
    private String text = "";
    private int width;

    public MapArtHud(MapArtController mapArt, ModConfig config, RouteHud panel) {
        this.mapArt = mapArt;
        this.config = config;
        this.panel = panel;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        String line = mapArt.foundLine();
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (!config.mapArtHud
                || line == null
                || player == null
                || minecraft.gui.screen() != null
                || minecraft.gui.hud.isHidden()
                || minecraft.getDebugOverlay().showDebugScreen()) {
            return;
        }
        float opacity = mapArt.foundOpacity();
        if (opacity < MIN_OPACITY) {
            return;
        }
        Font font = minecraft.font;
        if (!line.equals(text)) {
            text = line;
            width = font.width(text);
        }
        int right = graphics.guiWidth() - MARGIN;
        int left = right - width;
        int top = MARGIN + effectRows(player) * EFFECT_ROW;
        HudBox route = panel.area(graphics, minecraft);
        if (route != null && route.overlaps(new HudBox(left, top, right, top + font.lineHeight))) {
            top = route.bottom() + MARGIN;
        }
        graphics.text(font, text, left, top, ARGB.color(opacity, Palette.GOOD_DEAL), true);
    }

    /** How many rows of effect icons the game draws top right: none, one or two (good and bad). */
    private static int effectRows(LocalPlayer player) {
        boolean good = false;
        boolean bad = false;
        for (MobEffectInstance effect : player.getActiveEffects()) {
            if (effect.showIcon()) {
                if (effect.getEffect().value().isBeneficial()) {
                    good = true;
                } else {
                    bad = true;
                }
            }
        }
        return bad ? 2 : good ? 1 : 0;
    }
}
