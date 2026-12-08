package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * The open stops of the route, on the left of the screen. The next stop's way and
 * distance are on its marker in the world ({@link WorldMarkerHud}).
 */
final class RouteHud implements HudElement {
    private static final int MAX_STOPS = 5;
    private static final int MARGIN = 4;
    private static final int PADDING = 3;

    private record Line(String text, int color) {}

    private final SyncController controller;
    private final ModConfig config;

    RouteHud(SyncController controller, ModConfig config) {
        this.controller = controller;
        this.config = config;
    }

    private record Layout(List<Line> lines, HudBox box) {}

    @Override
    public void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        Layout layout = layout(graphics, minecraft);
        if (layout == null) {
            return;
        }
        HudBox box = layout.box();
        graphics.fill(box.left(), box.top(), box.right(), box.bottom(), Palette.BACKGROUND);
        int y = box.top() + PADDING;
        for (Line line : layout.lines()) {
            graphics.drawString(minecraft.font, line.text(), box.left() + PADDING, y, line.color(), true);
            y += minecraft.font.lineHeight + 1;
        }
    }

    /** Where the panel is this frame, or {@code null} when it is not shown: the world markers keep clear of it. */
    @Nullable HudBox area(GuiGraphics graphics, Minecraft minecraft) {
        Layout layout = layout(graphics, minecraft);
        return layout == null ? null : layout.box();
    }

    private @Nullable Layout layout(GuiGraphics graphics, Minecraft minecraft) {
        List<Stop> route = controller.route();
        LocalPlayer player = minecraft.player;
        if (!config.hud
                || route.isEmpty()
                || player == null
                || minecraft.options.hideGui
                || minecraft.getDebugOverlay().showDebugScreen()) {
            return null;
        }
        List<Line> lines = lines(route, PvcTradesClient.position(player).world());
        Font font = minecraft.font;
        int width = 0;
        for (Line line : lines) {
            width = Math.max(width, font.width(line.text()));
        }
        int height = lines.size() * (font.lineHeight + 1) - 1;
        int top = Math.max(MARGIN, (graphics.guiHeight() - height) / 3 - PADDING);
        return new Layout(lines, new HudBox(MARGIN, top, MARGIN + width + 2 * PADDING, top + height + 2 * PADDING));
    }

    private List<Line> lines(List<Stop> route, String world) {
        List<Line> lines = new ArrayList<>();
        String header = "PVC Trades route · " + route.size() + (route.size() == 1 ? " stop" : " stops");
        lines.add(new Line(controller.isConnected() ? header : header + " · offline", Palette.ACCENT));
        Stop next = route.getFirst();
        lines.add(new Line("1) " + RouteText.describe(next), Palette.TEXT));
        Position place = next.place();
        if (place.in(world) == null) {
            // No marker from this world (the End): the place, for the way there
            lines.add(new Line("   " + RouteText.location(place), Palette.SECONDARY));
        }
        for (int i = 1; i < Math.min(route.size(), MAX_STOPS); i++) {
            lines.add(new Line((i + 1) + ") " + RouteText.describe(route.get(i)), Palette.SECONDARY));
        }
        if (route.size() > MAX_STOPS) {
            lines.add(new Line("+" + (route.size() - MAX_STOPS) + " more", Palette.SECONDARY));
        }
        return lines;
    }
}
