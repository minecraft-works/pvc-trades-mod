package com.minecraftworks.pvctrades.client.hud;

import java.util.ArrayList;
import java.util.List;

import org.joml.Vector3fc;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.client.shops.DealsController;
import com.minecraftworks.pvctrades.client.shops.FoundShopsController;
import com.minecraftworks.pvctrades.client.shops.ShopkeeperHints;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.deals.DealText;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.marker.LabelGroups;
import com.minecraftworks.pvctrades.marker.PanelPosition;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
import com.minecraftworks.pvctrades.report.FoundShops;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RouteText;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * Markers in the world, drawn on the HUD at the places' screen positions: the route's
 * next stop (at the screen's edge when out of view), the shops the player found (the same, with their square: striped
 * while only spotted, grey when empty, black with trades), a hint over each shopkeeper the website doesn't list, and the
 * deals of the shop whose shopkeeper the crosshair is on: all its offers. Other shops get nothing.
 */
public final class WorldMarkerHud implements HudElement {
    /** How far from the screen's edge an edge marker stays. */
    private static final int EDGE_MARGIN = 16;

    /** Most offers an open label lists. */
    private static final int MAX_OFFERS = 6;
    /** Height of the route marker's point above the stop's block. */
    private static final double MARKER_HEIGHT = 1.2;
    /** Places further away are projected at this distance in their direction (inside the far plane). */
    private static final double PROJECTION_REACH = 32;
    /** A stop this many blocks higher or lower gets ▲/▼ and the difference: a floor or more, not a step. */
    private static final double HEIGHT_HINT = 8;

    private static final double MS_PER_SECOND = 1000;

    private record Placed(ShopDeals.Shop shop, double distance, ScreenPlacement placement) {}

    /** A marker's square, drawn at x, y at 100 %. */
    @FunctionalInterface
    private interface Square {
        void draw(int x, int y);
    }

    /**
     * A marker with its way.
     *
     * @param point where it is
     * @param text the way, beside the square or the edge arrow
     * @param arrowColour the edge arrow's colour
     * @param square the square drawn on the place
     * @param squareAtEdge whether the edge arrow has the square too, to tell it from the route's
     */
    private record Way(Vec3 point, String text, int arrowColour, Square square, boolean squareAtEdge) {}

    /** Most found shops marked at once in view, nearest first. */
    private static final int MAX_FOUND = 32;
    /** Most found shops out of view with an arrow at the screen's edge, nearest first. */
    private static final int MAX_FOUND_AT_EDGE = 3;

    private final SyncController route;
    private final RouteHud panel;
    private final DealsController deals;
    private final ShopkeeperHints hints;
    private final FoundShopsController found;
    private final ModConfig config;
    /** The route marker's texts: the way to the stop, and the edge arrow. */
    private final CachedText wayText = new CachedText();

    private final CachedText arrowText = new CachedText();
    /** The found shops' markers' texts, nearest first. */
    private final CachedText[] foundWay = new CachedText[MAX_FOUND + MAX_FOUND_AT_EDGE];

    private final CachedText[] foundArrow = new CachedText[MAX_FOUND + MAX_FOUND_AT_EDGE];

    public WorldMarkerHud(
            SyncController route,
            RouteHud panel,
            DealsController deals,
            ShopkeeperHints hints,
            FoundShopsController found,
            ModConfig config) {
        this.route = route;
        this.panel = panel;
        this.deals = deals;
        this.hints = hints;
        this.found = found;
        this.config = config;
        for (int i = 0; i < foundWay.length; i++) {
            foundWay[i] = new CachedText();
            foundArrow[i] = new CachedText();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.gui.hud.isHidden() || DebugText.shown(minecraft)) {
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
        if (config.foundShops && route.isInTradeWorld()) {
            drawFoundShops(graphics, minecraft, at, taken);
        }
        if (config.unknownShops) {
            drawHints(graphics, minecraft, taken);
        }
        if (config.deals) {
            drawShops(graphics, minecraft, player, delta.getGameTimeDeltaPartialTick(true), taken);
        }
    }

    private void drawRouteMarker(
            GuiGraphicsExtractor graphics, Minecraft minecraft, Stop stop, Position player, List<HudBox> taken) {
        Position here = stop.place().in(player.world());
        if (here == null) {
            return;
        }
        double distance = Math.hypot(here.x() + 0.5 - player.x(), here.z() + 0.5 - player.z());
        // Only the way: what the stop is, is in the panel. The square (or the edge arrow) has the
        // colour of the stop's world, as on the website: in another world, this place is the portal side
        int worldColour = Palette.world(stop.place().world());
        Way way = new Way(
                new Vec3(here.x() + 0.5, here.y() + MARKER_HEIGHT, here.z() + 0.5),
                RouteText.distance(distance) + height(here.y() - player.y()) + waiting(stop),
                worldColour,
                (x, y) -> Swatch.draw(graphics, x, y, Swatch.SIZE, worldColour),
                false);
        Vec3 point = way.point();
        drawWay(
                graphics,
                minecraft,
                way,
                place(graphics, minecraft, point.x, point.y, point.z),
                wayText,
                arrowText,
                taken);
    }

    /**
     * The shops the player found within the distance setting, nearest first, as the route's next stop: their square
     * (striped while only spotted, grey when empty, black with trades) with the distance. Labels that would overlap
     * become one, the nearest, with "+N" for the others. Out of view, the nearest few as an arrow with the square at the
     * screen's edge.
     */
    private void drawFoundShops(
            GuiGraphicsExtractor graphics, Minecraft minecraft, Position player, List<HudBox> taken) {
        List<Way> inView = new ArrayList<>();
        List<ScreenPlacement> placements = new ArrayList<>();
        List<LabelGroups.Box> boxes = new ArrayList<>();
        int slot = 0;
        int atEdge = 0;
        for (FoundShops.Shop shop : found.nearest()) {
            Position here = shop.place().in(player.world());
            if (here == null) {
                continue;
            }
            Vec3 point = new Vec3(here.x() + 0.5, shop.markerY(), here.z() + 0.5);
            double distance = Math.hypot(point.x - player.x(), point.z - player.z());
            if (distance > config.foundDistance) {
                continue;
            }
            ScreenPlacement placement = place(graphics, minecraft, point.x, point.y, point.z);
            FoundShops.Kind kind = shop.kind();
            Way way = new Way(
                    point,
                    RouteText.distance(distance) + height(here.y() - player.y()),
                    Palette.TEXT,
                    (x, y) -> ShopSquares.draw(graphics, x, y, kind),
                    true);
            if (placement.onScreen() && inView.size() < MAX_FOUND) {
                inView.add(way);
                placements.add(placement);
                boxes.add(ShopSquares.labelBox(placement, way.text(), minecraft.font, scale()));
            } else if (!placement.onScreen() && atEdge++ < MAX_FOUND_AT_EDGE) {
                drawWay(graphics, minecraft, way, placement, foundWay[slot], foundArrow[slot], taken);
                slot++;
            }
        }
        for (LabelGroups.Group group : LabelGroups.of(boxes)) {
            Way way = inView.get(group.leader());
            if (group.size() > 1) {
                way = new Way(
                        way.point(), way.text() + " +" + (group.size() - 1), way.arrowColour(), way.square(), true);
            }
            drawWay(graphics, minecraft, way, placements.get(group.leader()), foundWay[slot], foundArrow[slot], taken);
            slot++;
        }
    }

    /**
     * A marker with its way: a square on the place with the text beside it, clear of the crosshair; out of view, an
     * arrow and the text at the screen's edge, moved aside when something is in its way.
     */
    private void drawWay(
            GuiGraphicsExtractor graphics,
            Minecraft minecraft,
            Way way,
            ScreenPlacement placement,
            CachedText text,
            CachedText arrowCache,
            List<HudBox> taken) {
        Font font = minecraft.font;
        Component line = text.of(way.text(), font);
        Component arrow = arrowCache.of(placement.onScreen() ? "" : placement.arrow() + " ", font);
        float scale = scale();
        int squareWidth = Swatch.SIZE + Swatch.GAP;
        int lead = placement.onScreen() ? squareWidth : arrowCache.width() + (way.squareAtEdge() ? squareWidth : 0);
        double width = (lead + text.width()) * scale;
        double height = font.lineHeight * scale;
        double left = placement.onScreen() ? placement.x() - Swatch.SIZE * scale / 2.0 : placement.x() - width / 2.0;
        int top = (int) Math.round(placement.y() - height / 2.0);
        HudBox box =
                new HudBox((int) Math.round(left), top, (int) Math.round(left + width), (int) Math.round(top + height));
        if (!placement.onScreen()) {
            box = clear(box.within(graphics.guiWidth(), graphics.guiHeight()), taken, graphics);
        }
        graphics.pose().pushMatrix();
        graphics.pose().translate(box.left(), box.top());
        graphics.pose().scale(scale, scale);
        int squareTop = (font.lineHeight - Swatch.SIZE) / 2;
        if (placement.onScreen()) {
            way.square().draw(0, squareTop);
        } else {
            graphics.text(font, arrow, 0, 0, way.arrowColour(), true);
            if (way.squareAtEdge()) {
                way.square().draw(arrowCache.width(), squareTop);
            }
        }
        graphics.text(font, line, lead, 0, Palette.TEXT, true);
        graphics.pose().popMatrix();
        taken.add(box);
    }

    /**
     * A square, as the route marker's, over each shopkeeper the website doesn't list that is in view: open it to add
     * the shop. It stays on the shopkeeper; none at the screen's edge. Where found shops show, theirs is drawn instead.
     */
    private void drawHints(GuiGraphicsExtractor graphics, Minecraft minecraft, List<HudBox> taken) {
        float scale = scale();
        double size = Swatch.SIZE * scale;
        for (ShopkeeperHints.Hint hint : hints.hints()) {
            FoundShops.Shop shop = found.at(hint.place());
            if (shop != null && config.foundShops) {
                // Its found shop's marker is on it, with the distance
                continue;
            }
            Vec3 point = hint.point();
            ScreenPlacement placement = place(graphics, minecraft, point.x, point.y, point.z);
            if (!placement.onScreen()) {
                continue;
            }
            int left = (int) Math.round(placement.x() - size / 2.0);
            int top = (int) Math.round(placement.y() - size / 2.0);
            graphics.pose().pushMatrix();
            graphics.pose().translate(left, top);
            graphics.pose().scale(scale, scale);
            ShopSquares.draw(graphics, 0, 0, shop == null ? FoundShops.Kind.SPOTTED : shop.kind());
            graphics.pose().popMatrix();
            int side = (int) Math.round(size);
            taken.add(new HudBox(left, top, left + side, top + side));
        }
    }

    private void drawShops(
            GuiGraphicsExtractor graphics,
            Minecraft minecraft,
            LocalPlayer player,
            float partialTick,
            List<HudBox> taken) {
        Vec3 eyes = player.getEyePosition(partialTick);
        Vec3 view = player.getViewVector(partialTick);
        DealText.Nearby looked = DealText.lookedAt(
                deals.visible(),
                new Position(eyes.x, eyes.y, eyes.z, Position.OVERWORLD),
                new Position(view.x, view.y, view.z, Position.OVERWORLD));
        if (looked == null) {
            return;
        }
        Position place = looked.shop().place();
        ScreenPlacement placement =
                place(graphics, minecraft, place.x() + 0.5, place.y() + DealsController.LABEL_HEIGHT, place.z() + 0.5);
        Placed focus = new Placed(looked.shop(), looked.distance(), placement);
        Font font = minecraft.font;
        TextTable table = new TextTable(shopLines(focus, offers(focus, font)), font);
        HudBox box;
        float scale = scale();
        if (config.dealsFixed) {
            // Where the player put it; the shop keeps its small label so it shows which shop this is
            scale = table.fitScale(scale, graphics.guiWidth(), RouteHud.MARGIN);
            box = fixedBox(table, config.dealsPosition(), graphics, scale);
        } else {
            // The shop looked at always shows, moved aside when something is in its way
            box = box(table, focus.placement().x(), focus.placement().y(), scale);
            box = clear(box.within(graphics.guiWidth(), graphics.guiHeight()), taken, graphics);
        }
        draw(graphics, font, table, box, scale);
        taken.add(box);
        if (config.dealsFixed) {
            // Its small label shows which shop the box is about: always, moved aside when in the way
            TextTable small = new TextTable(shopLines(focus, List.of(summary(focus.shop()))), font);
            HudBox at = box(small, focus.placement().x(), focus.placement().y(), scale());
            at = clear(at.within(graphics.guiWidth(), graphics.guiHeight()), taken, graphics);
            draw(graphics, font, small, at, scale());
            taken.add(at);
        }
        // Only the shop looked at gets a label: labels popping up while walking past were too busy
    }

    private static List<TextTable.Row> shopLines(Placed label, List<TextTable.Row> body) {
        List<TextTable.Row> lines = new ArrayList<>();
        lines.add(TextTable.Row.text(DealText.header(label.shop(), label.distance()), Palette.SECONDARY));
        lines.addAll(body);
        return lines;
    }

    /** The box moved right of what it overlaps, or below it when there is no room on the right. */
    private static HudBox clear(HudBox box, List<HudBox> taken, GuiGraphicsExtractor graphics) {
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

    /**
     * The open label's lines: each offer as a trade line, give → get, then its Deal % and stock, in
     * columns lined up across the offers.
     */
    private static List<TextTable.Row> offers(Placed label, Font font) {
        List<ShopDeals.Offer> offers = label.shop().offers();
        List<TextTable.Row> lines = new ArrayList<>();
        for (ShopDeals.Offer offer : offers.subList(0, Math.min(offers.size(), MAX_OFFERS))) {
            String price = DealText.price(offer);
            lines.add(new TextTable.Row(
                    0,
                    List.of(
                            TextTable.text(
                                    TextTable.fit(price, RouteHud.MAX_ITEM_WIDTH, font, false), Palette.SECONDARY),
                            TextTable.text(price.isEmpty() ? "" : RouteText.ARROW, Palette.SECONDARY),
                            TextTable.bold(
                                    TextTable.fit(DealText.item(offer), RouteHud.MAX_ITEM_WIDTH, font, true),
                                    Palette.TEXT),
                            TextTable.text(DealText.deal(offer), dealColour(offer)),
                            TextTable.text(DealText.stock(offer), Palette.SECONDARY))));
        }
        if (offers.size() > MAX_OFFERS) {
            lines.add(TextTable.Row.text("+" + (offers.size() - MAX_OFFERS) + " more", Palette.SECONDARY));
        }
        return lines;
    }

    /** The closed label's line, e.g. "Elytra −18% · +2 more" with the Deal % in its colour. */
    private static TextTable.Row summary(ShopDeals.Shop shop) {
        ShopDeals.Offer offer = DealText.highlight(shop);
        String deal = DealText.deal(offer);
        int more = shop.offers().size() - 1;
        MutableComponent line = TextTable.bold(offer.item(), Palette.TEXT);
        if (!deal.isEmpty()) {
            line.append(TextTable.text(" " + deal, dealColour(offer)));
        }
        if (more > 0) {
            line.append(TextTable.text(" · +" + more + " more", Palette.SECONDARY));
        }
        return TextTable.Row.text(line);
    }

    private static int dealColour(ShopDeals.Offer offer) {
        Boolean good = offer.good();
        if (offer.estimate() || good == null) {
            return Palette.SECONDARY;
        }
        return good ? Palette.GOOD_DEAL : Palette.BAD_DEAL;
    }

    /** e.g. " ▲ 12" when the place is at least {@link #HEIGHT_HINT} blocks higher. */
    private static String height(double difference) {
        if (Math.abs(difference) < HEIGHT_HINT) {
            return "";
        }
        return (difference > 0 ? " ▲ " : " ▼ ") + Math.round(Math.abs(difference));
    }

    /** e.g. " · 3 s" while the player stays at the stop before it is ticked off; empty otherwise. */
    private String waiting(Stop stop) {
        long left = route.arrivalLeft(stop);
        return left < 0 ? "" : " · " + Math.max(1, (long) Math.ceil(left / MS_PER_SECOND)) + " s";
    }

    private static ScreenPlacement place(
            GuiGraphicsExtractor graphics, Minecraft minecraft, double x, double y, double z) {
        return place(minecraft, graphics.guiWidth(), graphics.guiHeight(), new Vec3(x, y, z));
    }

    /** Where a place in the world is on a GUI of the given size (public for the game test). */
    public static ScreenPlacement place(Minecraft minecraft, int width, int height, Vec3 point) {
        Camera camera = minecraft.gameRenderer.mainCamera();
        Vec3 offset = point.subtract(camera.position());
        Vector3fc left = camera.leftVector();
        Vector3fc up = camera.upVector();
        Vector3fc forward = camera.forwardVector();
        ScreenPlacement.View view = new ScreenPlacement.View(
                -(offset.x * left.x() + offset.y * left.y() + offset.z * left.z()),
                offset.x * up.x() + offset.y * up.y() + offset.z * up.z(),
                offset.x * forward.x() + offset.y * forward.y() + offset.z * forward.z());
        double[] near = ScreenPlacement.withinReach(offset.x, offset.y, offset.z, PROJECTION_REACH);
        Vec3 ndc = minecraft.gameRenderer.projectPointToScreen(camera.position().add(near[0], near[1], near[2]));
        return ScreenPlacement.place(view, ndc.x, ndc.y, width, height, EDGE_MARGIN);
    }

    /** A label's box on the screen at a size: centred on x, its bottom at y. */
    private static HudBox box(TextTable table, double x, double y, float scale) {
        int width = Math.round(table.width() * scale);
        int height = Math.round(table.height() * scale);
        int left = (int) Math.round(x - width / 2.0);
        int top = (int) Math.round(y - height);
        return new HudBox(left, top, left + width, top + height);
    }

    /** The open label's box at its fixed place on the screen. */
    private static HudBox fixedBox(
            TextTable table, PanelPosition position, GuiGraphicsExtractor graphics, float scale) {
        int width = Math.round(table.width() * scale);
        int height = Math.round(table.height() * scale);
        int[] corner = position.place(graphics.guiWidth(), graphics.guiHeight(), width, height, RouteHud.MARGIN);
        return new HudBox(corner[0], corner[1], corner[0] + width, corner[1] + height);
    }

    /** A label in its box, drawn at the box's size. */
    private static void draw(GuiGraphicsExtractor graphics, Font font, TextTable table, HudBox box, float scale) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(box.left(), box.top());
        graphics.pose().scale(scale, scale);
        table.draw(graphics, font);
        graphics.pose().popMatrix();
    }

    /** The markers' size setting. */
    private float scale() {
        return config.markerScale / 100f;
    }
}
