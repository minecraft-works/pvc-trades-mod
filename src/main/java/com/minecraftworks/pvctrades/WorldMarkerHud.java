package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.deals.DealText;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RoutePlanner;
import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * Markers in the world, drawn on the HUD at the places' screen positions: the route's
 * next stop (at the screen's edge when out of view), and the deals of the shops around
 * the player that are in view; the one nearest the crosshair lists all its offers.
 */
final class WorldMarkerHud implements HudElement {
    /** How far from the screen's edge an edge marker stays. */
    private static final int EDGE_MARGIN = 16;

    private static final int PADDING = 3;
    /** A shop label this close to the crosshair (GUI pixels) opens its offers. */
    private static final int FOCUS_RADIUS = 60;
    /** Most offers an open label lists. */
    private static final int MAX_OFFERS = 6;
    /** Height of the route marker's point above the stop's block. */
    private static final double MARKER_HEIGHT = 1.2;
    /** Places further away are projected at this distance in their direction (inside the far plane). */
    private static final double PROJECTION_REACH = 32;

    private record Segment(String text, int color) {}

    private record Line(List<Segment> segments) {
        static Line of(String text, int color) {
            return new Line(List.of(new Segment(text, color)));
        }

        int width(Font font) {
            return segments.stream()
                    .mapToInt(segment -> font.width(segment.text()))
                    .sum();
        }
    }

    private record Placed(ShopDeals.Shop shop, double distance, ScreenPlacement placement) {}

    private final SyncController route;
    private final RouteHud panel;
    private final DealsController deals;
    private final ModConfig config;

    WorldMarkerHud(SyncController route, RouteHud panel, DealsController deals, ModConfig config) {
        this.route = route;
        this.panel = panel;
        this.deals = deals;
        this.config = config;
    }

    @Override
    public void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null
                || minecraft.options.hideGui
                || minecraft.getDebugOverlay().showDebugScreen()) {
            return;
        }
        Position at = PvcTradesClient.position(player);
        List<HudBox> taken = new ArrayList<>();
        HudBox panelArea = panel.area(graphics, minecraft);
        if (panelArea != null) {
            taken.add(panelArea);
        }
        List<Stop> stops = route.route();
        if (config.hud && !stops.isEmpty()) {
            drawRouteMarker(graphics, minecraft, stops.getFirst(), at, taken);
        }
        if (config.deals) {
            drawShops(graphics, minecraft, taken);
        }
    }

    private void drawRouteMarker(
            GuiGraphics graphics, Minecraft minecraft, Stop stop, Position player, List<HudBox> taken) {
        Position here = stop.place().in(player.world());
        if (here == null) {
            return;
        }
        double distance = Math.hypot(here.x() + 0.5 - player.x(), here.z() + 0.5 - player.z());
        ScreenPlacement placement =
                place(graphics, minecraft, here.x() + 0.5, here.y() + MARKER_HEIGHT, here.z() + 0.5);
        // Only the way: what the stop is, is in the panel. In its world's colour, and named when it is
        // another world than the player's: this place is the portal side, the stop is beyond
        boolean otherWorld = !stop.place().world().equals(player.world());
        int worldColour = Palette.world(stop.place().world());
        List<Segment> segments = new ArrayList<>();
        segments.add(new Segment((placement.onScreen() ? "◆" : placement.arrow()) + " ", worldColour));
        segments.add(new Segment(RouteText.distance(distance) + height(here.y() - player.y()), Palette.TEXT));
        if (otherWorld) {
            segments.add(new Segment(" · " + RouteText.worldName(stop.place().world()), worldColour));
        }
        Line line = new Line(segments);
        Font font = minecraft.font;
        float scale = scale();
        double width = line.width(font) * scale;
        double height = font.lineHeight * scale;
        // In view, the ◆ is on the spot and the distance beside it, clear of the crosshair
        double left = placement.onScreen()
                ? placement.x() - font.width(line.segments().getFirst().text()) * scale / 2.0
                : placement.x() - width / 2.0;
        int top = (int) Math.round(placement.y() - height / 2.0);
        HudBox box =
                new HudBox((int) Math.round(left), top, (int) Math.round(left + width), (int) Math.round(top + height));
        if (!placement.onScreen()) {
            box = clear(box.within(graphics.guiWidth(), graphics.guiHeight()), taken, graphics);
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(box.left(), box.top());
        graphics.pose().scale(scale, scale);
        int x = 0;
        for (Segment segment : line.segments()) {
            graphics.drawString(font, segment.text(), x, 0, segment.color(), true);
            x += font.width(segment.text());
        }
        graphics.pose().popMatrix();
        taken.add(box);
    }

    private void drawShops(GuiGraphics graphics, Minecraft minecraft, List<HudBox> taken) {
        List<Placed> placed = new ArrayList<>();
        for (DealText.Nearby near : deals.visible()) {
            Position place = near.shop().place();
            ScreenPlacement placement = place(
                    graphics, minecraft, place.x() + 0.5, place.y() + DealsController.LABEL_HEIGHT, place.z() + 0.5);
            if (placement.onScreen()) {
                placed.add(new Placed(near.shop(), near.distance(), placement));
            }
        }
        @Nullable Placed focus = null;
        for (Placed label : placed) {
            double fromCentre = label.placement().distanceFromCentre(graphics.guiWidth(), graphics.guiHeight());
            if (fromCentre <= FOCUS_RADIUS
                    && (focus == null
                            || fromCentre
                                    < focus.placement()
                                            .distanceFromCentre(graphics.guiWidth(), graphics.guiHeight()))) {
                focus = label;
            }
        }
        Font font = minecraft.font;
        if (focus != null) {
            // The shop looked at always shows, moved aside when something is in its way
            List<Line> lines = shopLines(focus, offers(focus));
            HudBox box =
                    box(font, lines, focus.placement().x(), focus.placement().y(), scale());
            box = clear(box.within(graphics.guiWidth(), graphics.guiHeight()), taken, graphics);
            draw(graphics, font, lines, box, scale());
            taken.add(box);
        }
        for (Placed label : placed) {
            if (label.equals(focus)) {
                continue;
            }
            List<Line> lines = shopLines(label, List.of(summary(label.shop())));
            HudBox box =
                    box(font, lines, label.placement().x(), label.placement().y(), scale());
            // Other shops only where there is room: the route and the shop looked at come first
            if (taken.stream().noneMatch(box::overlaps)) {
                draw(graphics, font, lines, box, scale());
                taken.add(box);
            }
        }
    }

    private static List<Line> shopLines(Placed label, List<Line> body) {
        List<Line> lines = new ArrayList<>();
        lines.add(Line.of(DealText.header(label.shop(), label.distance()), Palette.SECONDARY));
        lines.addAll(body);
        return lines;
    }

    /** The box moved right of what it overlaps, or below it when there is no room on the right. */
    private static HudBox clear(HudBox box, List<HudBox> taken, GuiGraphics graphics) {
        HudBox moved = box;
        for (HudBox other : taken) {
            if (!moved.overlaps(other)) {
                continue;
            }
            HudBox right = moved.moveBy(other.right() + 2 - moved.left(), 0);
            moved = right.right() <= graphics.guiWidth()
                    ? right
                    : moved.moveBy(0, other.bottom() + 2 - moved.top())
                            .within(graphics.guiWidth(), graphics.guiHeight());
        }
        return moved;
    }

    /** The open label's lines: each offer with its price, Deal % and stock. */
    private static List<Line> offers(Placed label) {
        List<ShopDeals.Offer> offers = label.shop().offers();
        List<Line> lines = new ArrayList<>();
        for (ShopDeals.Offer offer : offers.subList(0, Math.min(offers.size(), MAX_OFFERS))) {
            List<Segment> segments = new ArrayList<>();
            segments.add(new Segment(DealText.item(offer) + " for " + DealText.price(offer), Palette.TEXT));
            String deal = DealText.deal(offer);
            if (!deal.isEmpty()) {
                segments.add(new Segment(" " + deal, dealColour(offer)));
            }
            String stock = DealText.stock(offer);
            if (!stock.isEmpty()) {
                segments.add(new Segment(" · " + stock, Palette.SECONDARY));
            }
            lines.add(new Line(segments));
        }
        if (offers.size() > MAX_OFFERS) {
            lines.add(Line.of("+" + (offers.size() - MAX_OFFERS) + " more", Palette.SECONDARY));
        }
        return lines;
    }

    /** The closed label's line, e.g. "Elytra −18% · +2 more" with the Deal % in its colour. */
    private static Line summary(ShopDeals.Shop shop) {
        ShopDeals.Offer offer = DealText.highlight(shop);
        String deal = DealText.deal(offer);
        int more = shop.offers().size() - 1;
        List<Segment> segments = new ArrayList<>();
        segments.add(new Segment(offer.item(), Palette.TEXT));
        if (!deal.isEmpty()) {
            segments.add(new Segment(" " + deal, dealColour(offer)));
        }
        if (more > 0) {
            segments.add(new Segment(" · +" + more + " more", Palette.SECONDARY));
        }
        return new Line(segments);
    }

    private static int dealColour(ShopDeals.Offer offer) {
        Boolean good = offer.good();
        if (offer.estimate() || good == null) {
            return Palette.SECONDARY;
        }
        return good ? Palette.GOOD_DEAL : Palette.BAD_DEAL;
    }

    /** e.g. " ▲ 12" when the place is more than the arrival distance higher. */
    private static String height(double difference) {
        if (Math.abs(difference) < RoutePlanner.ARRIVAL_DISTANCE) {
            return "";
        }
        return (difference > 0 ? " ▲ " : " ▼ ") + Math.round(Math.abs(difference));
    }

    private static ScreenPlacement place(GuiGraphics graphics, Minecraft minecraft, double x, double y, double z) {
        return place(minecraft, graphics.guiWidth(), graphics.guiHeight(), new Vec3(x, y, z));
    }

    /** Where a place in the world is on a GUI of the given size (package-private for the game test). */
    static ScreenPlacement place(Minecraft minecraft, int width, int height, Vec3 point) {
        Vec3 camera = minecraft.gameRenderer.getMainCamera().position();
        Vec3 offset = point.subtract(camera);
        double[] near = ScreenPlacement.withinReach(offset.x, offset.y, offset.z, PROJECTION_REACH);
        Vec3 ndc = minecraft.gameRenderer.projectPointToScreen(camera.add(near[0], near[1], near[2]));
        return ScreenPlacement.place(ndc.x, ndc.y, ndc.z, width, height, EDGE_MARGIN);
    }

    private static int height(Font font, List<Line> lines) {
        return lines.size() * (font.lineHeight + 1) - 1 + 2 * PADDING;
    }

    private static int width(Font font, List<Line> lines) {
        return lines.stream().mapToInt(line -> line.width(font)).max().orElse(0) + 2 * PADDING;
    }

    /** A label's box on the screen at a size: centred on x, its bottom at y. */
    private static HudBox box(Font font, List<Line> lines, double x, double y, float scale) {
        int width = Math.round(width(font, lines) * scale);
        int height = Math.round(height(font, lines) * scale);
        int left = (int) Math.round(x - width / 2.0);
        int top = (int) Math.round(y - height);
        return new HudBox(left, top, left + width, top + height);
    }

    /** A label in its box, drawn at the box's size. */
    private static void draw(GuiGraphics graphics, Font font, List<Line> lines, HudBox box, float scale) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(box.left(), box.top());
        graphics.pose().scale(scale, scale);
        graphics.fill(0, 0, width(font, lines), height(font, lines), Palette.BACKGROUND);
        int y = PADDING;
        for (Line line : lines) {
            int x = PADDING;
            for (Segment segment : line.segments()) {
                graphics.drawString(font, segment.text(), x, y, segment.color(), true);
                x += font.width(segment.text());
            }
            y += font.lineHeight + 1;
        }
        graphics.pose().popMatrix();
    }

    /** The markers' size setting. */
    private float scale() {
        return config.markerScale / 100f;
    }
}
