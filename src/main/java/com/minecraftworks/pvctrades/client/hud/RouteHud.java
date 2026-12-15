package com.minecraftworks.pvctrades.client.hud;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.route.RoutePlan;
import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * The open stops of the route, on the left of the screen: each with a square in its world's
 * colour, the next one bright. The way to it is on its marker ({@link WorldMarkerHud}).
 */
public final class RouteHud implements HudElement {
    private static final int MAX_STOPS = 4;
    static final int MARGIN = 4;
    /** The widest an item (what you hand over, what you get) or a shop may be, unscaled; longer ends in "…". */
    static final int MAX_ITEM_WIDTH = 150;

    static final int MAX_SHOP_WIDTH = 80;

    /** A stop, give → get in columns: the get side bold in the row's colour, the rest muted. */
    private static TextTable.Row stop(Stop stop, int color, Font font) {
        RouteText.TradeLine line = RouteText.line(stop);
        String shop = line.shop();
        return new TextTable.Row(
                Palette.world(stop.place().world()),
                List.of(
                        TextTable.text(TextTable.fit(line.give(), MAX_ITEM_WIDTH, font, false), Palette.SECONDARY),
                        TextTable.text(line.give().isEmpty() ? "" : RouteText.ARROW, Palette.SECONDARY),
                        TextTable.bold(TextTable.fit(line.get(), MAX_ITEM_WIDTH, font, true), color),
                        TextTable.text(
                                shop == null ? "" : TextTable.fit(shop, MAX_SHOP_WIDTH, font, false),
                                Palette.SECONDARY)));
    }

    private final SyncController controller;
    private final ModConfig config;
    /** The panel's lines as last laid out, and what they show: drawn again each frame, worked out once a change. */
    private @Nullable TextTable table;

    private @Nullable List<Stop> tableRoute;
    private RoutePlan.Mode tableMode = RoutePlan.Mode.DYNAMIC;
    private boolean tableConnected;

    public RouteHud(SyncController controller, ModConfig config) {
        this.controller = controller;
        this.config = config;
    }

    /** The panel unscaled, and where it is on the screen (scaled). */
    private record Layout(TextTable table, float scale, HudBox box) {}

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        Layout layout = layout(graphics, minecraft);
        if (layout == null) {
            return;
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(layout.box().left(), layout.box().top());
        graphics.pose().scale(layout.scale(), layout.scale());
        layout.table().draw(graphics, minecraft.font);
        graphics.pose().popMatrix();
    }

    /** Where the panel is this frame, or {@code null} when it is not shown: the world markers keep clear of it. */
    @Nullable HudBox area(GuiGraphicsExtractor graphics, Minecraft minecraft) {
        Layout layout = layout(graphics, minecraft);
        return layout == null ? null : layout.box();
    }

    private @Nullable Layout layout(GuiGraphicsExtractor graphics, Minecraft minecraft) {
        List<Stop> route = controller.route();
        LocalPlayer player = minecraft.player;
        if (!config.hud
                || route.isEmpty()
                || player == null
                || minecraft.gui.hud.isHidden()
                || minecraft.getDebugOverlay().showDebugScreen()) {
            return null;
        }
        TextTable table = table(route, minecraft.font);
        int width = table.width();
        int height = table.height();
        float scale = table.fitScale(config.panelScale / 100f, graphics.guiWidth(), MARGIN);
        int screenWidth = Math.round(width * scale);
        int screenHeight = Math.round(height * scale);
        int[] corner =
                config.panel().place(graphics.guiWidth(), graphics.guiHeight(), screenWidth, screenHeight, MARGIN);
        return new Layout(
                table, scale, new HudBox(corner[0], corner[1], corner[0] + screenWidth, corner[1] + screenHeight));
    }

    /**
     * The panel's lines: the same as last frame while the route (planned again only on a change or after moving), its
     * mode and the connection are.
     */
    @SuppressWarnings("ReferenceEquality") // on purpose: the route is a new list each time it is planned
    private TextTable table(List<Stop> route, Font font) {
        RoutePlan.Mode mode = controller.routeMode();
        boolean connected = controller.isConnected();
        TextTable kept = table;
        if (kept == null || route != tableRoute || mode != tableMode || connected != tableConnected) {
            kept = new TextTable(rows(route, font, mode, connected), font);
            table = kept;
            tableRoute = route;
            tableMode = mode;
            tableConnected = connected;
        }
        return kept;
    }

    private static List<TextTable.Row> rows(List<Stop> route, Font font, RoutePlan.Mode mode, boolean connected) {
        List<TextTable.Row> lines = new ArrayList<>();
        String header = "Route · " + route.size() + (route.size() == 1 ? " stop" : " stops");
        if (mode == RoutePlan.Mode.STATIC) {
            header += " · static";
        }
        lines.add(TextTable.Row.text(connected ? header : header + " · offline", Palette.ACCENT));
        for (int i = 0; i < Math.min(route.size(), MAX_STOPS); i++) {
            lines.add(stop(route.get(i), i == 0 ? Palette.TEXT : Palette.SECONDARY, font));
        }
        if (route.size() > MAX_STOPS) {
            lines.add(TextTable.Row.text("+" + (route.size() - MAX_STOPS) + " more", Palette.SECONDARY));
        }
        return lines;
    }
}
