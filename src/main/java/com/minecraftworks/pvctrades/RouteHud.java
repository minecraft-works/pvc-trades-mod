package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * The open stops of the route, on the left of the screen: each with a square in its world's
 * colour, the next one bright. The way to it is on its marker ({@link WorldMarkerHud}).
 */
final class RouteHud implements HudElement {
    private static final int MAX_STOPS = 4;
    private static final int MARGIN = 4;
    private static final int PADDING = 3;

    /** A line: a square in a world's colour (none when 0), then text. */
    private record Line(int square, Component text) {
        static Line text(String text, int color) {
            return new Line(0, Component.literal(text).withColor(rgb(color)));
        }

        /** A stop, give → get: the get side bold in the row's colour, the rest muted. */
        static Line stop(Stop stop, int color) {
            RouteText.TradeLine line = RouteText.line(stop);
            return new Line(
                    Palette.world(stop.place().world()),
                    Component.literal(line.lead())
                            .withColor(rgb(Palette.SECONDARY))
                            .append(Component.literal(line.get())
                                    .withColor(rgb(color))
                                    .withStyle(ChatFormatting.BOLD))
                            .append(Component.literal(line.tail()).withColor(rgb(Palette.SECONDARY))));
        }

        /** A style's colour has no alpha: the panel's text takes it from the line. */
        private static int rgb(int argb) {
            return argb & 0xFFFFFF;
        }

        int indent() {
            return square == 0 ? 0 : Swatch.SIZE + Swatch.GAP;
        }

        int width(Font font) {
            return indent() + font.width(text);
        }
    }

    private final SyncController controller;
    private final ModConfig config;

    RouteHud(SyncController controller, ModConfig config) {
        this.controller = controller;
        this.config = config;
    }

    /** The lines, their size unscaled, and where the panel is on the screen (scaled). */
    private record Layout(List<Line> lines, int width, int height, float scale, HudBox box) {}

    @Override
    public void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        Layout layout = layout(graphics, minecraft);
        if (layout == null) {
            return;
        }
        Font font = minecraft.font;
        graphics.pose().pushMatrix();
        graphics.pose().translate(layout.box().left(), layout.box().top());
        graphics.pose().scale(layout.scale(), layout.scale());
        graphics.fill(0, 0, layout.width(), layout.height(), Palette.BACKGROUND);
        int y = PADDING;
        for (Line line : layout.lines()) {
            if (line.square() != 0) {
                Swatch.draw(graphics, PADDING, y + (font.lineHeight - 1 - Swatch.SIZE) / 2, Swatch.SIZE, line.square());
            }
            graphics.drawString(font, line.text(), PADDING + line.indent(), y, Palette.TEXT, true);
            y += font.lineHeight + 1;
        }
        graphics.pose().popMatrix();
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
        List<Line> lines = lines(route);
        Font font = minecraft.font;
        int width = 0;
        for (Line line : lines) {
            width = Math.max(width, line.width(font));
        }
        width += 2 * PADDING;
        int height = lines.size() * (font.lineHeight + 1) - 1 + 2 * PADDING;
        float scale = config.panelScale / 100f;
        int screenWidth = Math.round(width * scale);
        int screenHeight = Math.round(height * scale);
        int[] corner =
                config.panel().place(graphics.guiWidth(), graphics.guiHeight(), screenWidth, screenHeight, MARGIN);
        return new Layout(
                lines,
                width,
                height,
                scale,
                new HudBox(corner[0], corner[1], corner[0] + screenWidth, corner[1] + screenHeight));
    }

    private List<Line> lines(List<Stop> route) {
        List<Line> lines = new ArrayList<>();
        String header = "Route · " + route.size() + (route.size() == 1 ? " stop" : " stops");
        lines.add(Line.text(controller.isConnected() ? header : header + " · offline", Palette.ACCENT));
        for (int i = 0; i < Math.min(route.size(), MAX_STOPS); i++) {
            lines.add(Line.stop(route.get(i), i == 0 ? Palette.TEXT : Palette.SECONDARY));
        }
        if (route.size() > MAX_STOPS) {
            lines.add(Line.text("+" + (route.size() - MAX_STOPS) + " more", Palette.SECONDARY));
        }
        return lines;
    }
}
