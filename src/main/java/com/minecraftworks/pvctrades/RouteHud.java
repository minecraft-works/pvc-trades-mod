package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;

/** The open stops of the route, on the left of the screen: the next one with its place, way and distance. */
final class RouteHud implements HudElement {
    private static final int MAX_STOPS = 5;
    private static final int MARGIN = 4;
    private static final int PADDING = 3;
    // The web app's Pale Garden palette (ARGB; the background is translucent)
    private static final int BACKGROUND = 0x90201A1D;
    private static final int ACCENT = 0xFFA9C29A;
    private static final int TEXT = 0xFFF2EEE8;
    private static final int SECONDARY = 0xFFB8AEB0;
    private static final int NETHER = 0xFFE8913A;

    private record Line(String text, int color) {}

    private final SyncController controller;
    private final ModConfig config;

    RouteHud(SyncController controller, ModConfig config) {
        this.controller = controller;
        this.config = config;
    }

    @Override
    public void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        List<Stop> route = controller.route();
        if (!config.hud
                || route.isEmpty()
                || minecraft.player == null
                || minecraft.options.hideGui
                || minecraft.getDebugOverlay().showDebugScreen()) {
            return;
        }
        List<Line> lines = lines(route, PvcTradesClient.position(minecraft.player), minecraft.player.getYRot());
        Font font = minecraft.font;
        int width = 0;
        for (Line line : lines) {
            width = Math.max(width, font.width(line.text()));
        }
        int height = lines.size() * (font.lineHeight + 1) - 1;
        int x = MARGIN + PADDING;
        int y = Math.max(MARGIN + PADDING, (graphics.guiHeight() - height) / 3);
        graphics.fill(x - PADDING, y - PADDING, x + width + PADDING, y + height + PADDING, BACKGROUND);
        for (Line line : lines) {
            graphics.drawString(font, line.text(), x, y, line.color(), true);
            y += font.lineHeight + 1;
        }
    }

    private List<Line> lines(List<Stop> route, Position player, float yaw) {
        List<Line> lines = new ArrayList<>();
        String header = "PVC Trades route · " + route.size() + (route.size() == 1 ? " stop" : " stops");
        lines.add(new Line(controller.isConnected() ? header : header + " · offline", ACCENT));
        Stop next = route.getFirst();
        lines.add(new Line("1) " + RouteText.describe(next), TEXT));
        lines.add(new Line(
                "   " + wayTo(next.place(), player, yaw),
                Position.NETHER.equals(next.place().world()) ? NETHER : SECONDARY));
        for (int i = 1; i < Math.min(route.size(), MAX_STOPS); i++) {
            lines.add(new Line((i + 1) + ") " + RouteText.describe(route.get(i)), SECONDARY));
        }
        if (route.size() > MAX_STOPS) {
            lines.add(new Line("+" + (route.size() - MAX_STOPS) + " more", SECONDARY));
        }
        return lines;
    }

    /** e.g. "100, 64, 200 · 120 m ↗"; to another world, the way to its place in this one. */
    private static String wayTo(Position place, Position player, float yaw) {
        String location = RouteText.location(place);
        Position here = place.in(player.world());
        if (here == null) {
            return location;
        }
        double distance = Math.hypot(here.x() - player.x(), here.z() - player.z());
        return location + " · " + RouteText.distance(distance) + " " + RouteText.arrow(player, here, yaw);
    }
}
