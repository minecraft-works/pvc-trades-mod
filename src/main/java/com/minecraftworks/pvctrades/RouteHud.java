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

import com.minecraftworks.pvctrades.marker.TextFit;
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

    /** The widest an item (what you hand over, what you get) or a shop may be, unscaled; longer ends in "…". */
    private static final int MAX_ITEM_WIDTH = 110;

    private static final int MAX_SHOP_WIDTH = 80;
    private static final int COLUMN_GAP = 4;

    /**
     * A line: a square in a world's colour (none when 0), then its cells. A stop has four, in columns
     * lined up with the other stops: what you hand over, the arrow, what you get, the shop. Other lines
     * have one, as wide as it needs.
     */
    private record Line(int square, List<Component> cells) {
        static Line text(String text, int color) {
            return new Line(0, List.of(Component.literal(text).withColor(rgb(color))));
        }

        /** A stop, give → get: the get side bold in the row's colour, the rest muted. */
        static Line stop(Stop stop, int color, Font font) {
            RouteText.TradeLine line = RouteText.line(stop);
            String shop = line.shop();
            return new Line(
                    Palette.world(stop.place().world()),
                    List.of(
                            muted(TextFit.fit(line.give(), MAX_ITEM_WIDTH, font::width)),
                            muted(line.give().isEmpty() ? "" : RouteText.ARROW),
                            Component.literal(TextFit.fit(line.get(), MAX_ITEM_WIDTH, text -> font.width(bold(text))))
                                    .withColor(rgb(color))
                                    .withStyle(ChatFormatting.BOLD),
                            muted(shop == null ? "" : TextFit.fit(shop, MAX_SHOP_WIDTH, font::width))));
        }

        private static Component muted(String text) {
            return Component.literal(text).withColor(rgb(Palette.SECONDARY));
        }

        private static Component bold(String text) {
            return Component.literal(text).withStyle(ChatFormatting.BOLD);
        }

        /** A style's colour has no alpha: the panel's text takes it from the line. */
        private static int rgb(int argb) {
            return argb & 0xFFFFFF;
        }

        int indent() {
            return square == 0 ? 0 : Swatch.SIZE + Swatch.GAP;
        }

        boolean isStop() {
            return cells.size() > 1;
        }
    }

    /**
     * Where each column of the stops starts, after the square, and how wide all of them are: each as
     * wide as its widest cell, an empty column (no shop on any stop) left out.
     */
    private record Columns(List<Integer> starts, int width) {
        static Columns of(List<Line> lines, Font font) {
            int[] widths = new int[4];
            for (Line line : lines) {
                if (line.isStop()) {
                    for (int i = 0; i < widths.length; i++) {
                        widths[i] = Math.max(widths[i], font.width(line.cells().get(i)));
                    }
                }
            }
            List<Integer> starts = new ArrayList<>();
            int x = 0;
            for (int width : widths) {
                starts.add(x);
                if (width > 0) {
                    x += width + COLUMN_GAP;
                }
            }
            return new Columns(List.copyOf(starts), Math.max(0, x - COLUMN_GAP));
        }
    }

    private final SyncController controller;
    private final ModConfig config;

    RouteHud(SyncController controller, ModConfig config) {
        this.controller = controller;
        this.config = config;
    }

    /** The lines, their columns, their size unscaled, and where the panel is on the screen (scaled). */
    private record Layout(List<Line> lines, Columns columns, int width, int height, float scale, HudBox box) {}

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
            int x = PADDING + line.indent();
            if (line.isStop()) {
                for (int i = 0; i < line.cells().size(); i++) {
                    graphics.drawString(
                            font,
                            line.cells().get(i),
                            x + layout.columns().starts().get(i),
                            y,
                            Palette.TEXT,
                            true);
                }
            } else {
                graphics.drawString(font, line.cells().getFirst(), x, y, Palette.TEXT, true);
            }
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
        Font font = minecraft.font;
        List<Line> lines = lines(route, font);
        Columns columns = Columns.of(lines, font);
        int width = 0;
        for (Line line : lines) {
            width = Math.max(
                    width,
                    line.indent()
                            + (line.isStop()
                                    ? columns.width()
                                    : font.width(line.cells().getFirst())));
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
                columns,
                width,
                height,
                scale,
                new HudBox(corner[0], corner[1], corner[0] + screenWidth, corner[1] + screenHeight));
    }

    private List<Line> lines(List<Stop> route, Font font) {
        List<Line> lines = new ArrayList<>();
        String header = "Route · " + route.size() + (route.size() == 1 ? " stop" : " stops");
        lines.add(Line.text(controller.isConnected() ? header : header + " · offline", Palette.ACCENT));
        for (int i = 0; i < Math.min(route.size(), MAX_STOPS); i++) {
            lines.add(Line.stop(route.get(i), i == 0 ? Palette.TEXT : Palette.SECONDARY, font));
        }
        if (route.size() > MAX_STOPS) {
            lines.add(Line.text("+" + (route.size() - MAX_STOPS) + " more", Palette.SECONDARY));
        }
        return lines;
    }
}
