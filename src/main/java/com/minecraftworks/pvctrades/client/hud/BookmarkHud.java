package com.minecraftworks.pvctrades.client.hud;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import com.minecraftworks.pvctrades.ModConfig;
import com.minecraftworks.pvctrades.PvcTradesClient;
import com.minecraftworks.pvctrades.bookmark.Bookmark;
import com.minecraftworks.pvctrades.bookmark.BookmarkBar;
import com.minecraftworks.pvctrades.client.sync.SyncController;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.RouteText;

/**
 * Draws personal bookmarks on the HUD:
 * <ul>
 *   <li>Near bookmarks (within {@link Bookmark#NEAR_DISTANCE} = 128 blocks) appear at their projected 3D location.</li>
 *   <li>Far bookmarks (beyond 128 blocks, or off-screen near ones) stay on a compact top-of-screen horizon bar so
 *       distant places stay out of focus.</li>
 * </ul>
 */
public final class BookmarkHud implements HudElement {
    private static final int TOP_BAR_Y = 8;
    private static final int PIP_HALF = 2;
    private static final int HALO_PAD = 2;
    private static final int HALO_ALPHA = 0x55000000;
    private static final int BORDER_WHITE = 0xFFFFFFFF;
    private static final int LABEL_GAP = 4;

    private final SyncController controller;
    private final ModConfig config;

    private record FarMark(Bookmark bookmark, int x, double distance) {}

    public BookmarkHud(SyncController controller, ModConfig config) {
        this.controller = controller;
        this.config = config;
    }

    /** {@code /pvctrades bookmark add|link <label>|show true|false}. */
    public static LiteralArgumentBuilder<FabricClientCommandSource> command(
            SyncController controller, ModConfig config, Consumer<String> say) {
        return literal("bookmark")
                .then(literal("add").executes(context -> {
                    Bookmark created = controller.addBookmark(
                            PvcTradesClient.position(context.getSource().getPlayer()));
                    Minecraft.getInstance()
                            .gui
                            .hud
                            .getChat()
                            .addClientSystemMessage(Component.literal("[PVC Trades] ")
                                    .withStyle(ChatFormatting.GREEN)
                                    .append(Component.literal("■ ").withStyle(Style.EMPTY.withColor(created.rgb())))
                                    .append(Component.literal("Bookmark added at " + created.displayLabel() + ".")
                                            .withStyle(ChatFormatting.WHITE)));
                    return 1;
                }))
                .then(literal("link")
                        .then(argument("label", StringArgumentType.greedyString())
                                .executes(context -> {
                                    String label = StringArgumentType.getString(context, "label");
                                    String error = controller.linkBookmark(
                                            label,
                                            PvcTradesClient.position(
                                                    context.getSource().getPlayer()));
                                    say.accept(
                                            error != null
                                                    ? error
                                                    : "Linked portal position to \"" + label.trim() + "\".");
                                    return 1;
                                })))
                .then(literal("show")
                        .then(argument("visible", BoolArgumentType.bool()).executes(context -> {
                            boolean visible = BoolArgumentType.getBool(context, "visible");
                            config.bookmarks = visible;
                            config.save();
                            say.accept(visible ? "Bookmarks shown." : "Bookmarks hidden.");
                            return 1;
                        })));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        if (!config.bookmarks) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.gui.hud.isHidden() || DebugText.shown(minecraft)) {
            return;
        }
        List<Bookmark> all = controller.bookmarks();
        if (all.isEmpty()) {
            return;
        }
        Position at = PvcTradesClient.position(player);
        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        float yaw = player.getYRot();
        List<FarMark> topBar = new ArrayList<>();

        for (Bookmark bm : all) {
            if (bm.disabled()) {
                continue;
            }
            Bookmark.Point spot = bm.coordsInWorld(at.world());
            if (spot == null) {
                continue;
            }
            double distance = spot.distanceFrom(at.x(), at.z());
            if (spot.isNear(at.x(), at.z())) {
                Vec3 point = new Vec3(spot.x() + 0.5, spot.y() + 0.5, spot.z() + 0.5);
                ScreenPlacement placement = WorldMarkerHud.place(minecraft, width, height, point);
                if (placement.onScreen()) {
                    drawNear(graphics, minecraft.font, bm, placement, distance);
                    continue;
                }
            }
            double deltaYaw = BookmarkBar.relativeYaw(at.x(), at.z(), yaw, spot.x() + 0.5, spot.z() + 0.5);
            topBar.add(new FarMark(bm, BookmarkBar.barX(deltaYaw, width), distance));
        }

        drawTopBar(graphics, minecraft.font, topBar);
    }

    private void drawNear(
            GuiGraphicsExtractor graphics, Font font, Bookmark bm, ScreenPlacement placement, double distance) {
        float scale = config.markerScale / 100f;
        int cx = (int) Math.round(placement.x());
        int cy = (int) Math.round(placement.y());
        String text = bm.displayLabel() + " · " + RouteText.distance(distance);

        graphics.pose().pushMatrix();
        graphics.pose().translate(cx, cy);
        graphics.pose().scale(scale, scale);
        drawEmissivePip(graphics, 0, 0, bm);
        int textWidth = font.width(text);
        graphics.text(font, text, -textWidth / 2, PIP_HALF + HALO_PAD + 2, Palette.TEXT, true);
        graphics.pose().popMatrix();
    }

    private void drawTopBar(GuiGraphicsExtractor graphics, Font font, List<FarMark> marks) {
        if (marks.isEmpty()) {
            return;
        }
        // Nearest first so closer far-bookmarks win label space if two overlap on the top bar
        marks.sort(Comparator.comparingDouble(FarMark::distance));
        List<HudBox> labelBoxes = new ArrayList<>();
        int labelY = TOP_BAR_Y + PIP_HALF + HALO_PAD + 2;

        for (FarMark mark : marks) {
            drawEmissivePip(graphics, mark.x(), TOP_BAR_Y, mark.bookmark());
            if (!config.bookmarkFarLabels) {
                continue;
            }
            String text = mark.bookmark().displayLabel() + " · " + RouteText.distance(mark.distance());
            int textWidth = font.width(text);
            int left = mark.x() - textWidth / 2;
            HudBox box = new HudBox(left - LABEL_GAP, labelY, left + textWidth + LABEL_GAP, labelY + font.lineHeight);
            if (!overlapsAny(box, labelBoxes)) {
                graphics.text(font, text, left, labelY, Palette.TEXT, true);
                labelBoxes.add(box);
            }
        }
    }

    /** Fullbright glowing square: translucent outer halo, crisp white border, bright emissive core. */
    private static void drawEmissivePip(GuiGraphicsExtractor graphics, int cx, int cy, Bookmark bm) {
        int halo = HALO_ALPHA | bm.rgb();
        int outer = PIP_HALF + HALO_PAD;
        graphics.fill(cx - outer, cy - outer, cx + outer + 1, cy + outer + 1, halo);
        graphics.fill(cx - PIP_HALF - 1, cy - PIP_HALF - 1, cx + PIP_HALF + 2, cy + PIP_HALF + 2, BORDER_WHITE);
        graphics.fill(cx - PIP_HALF, cy - PIP_HALF, cx + PIP_HALF + 1, cy + PIP_HALF + 1, bm.argb());
    }

    private static boolean overlapsAny(HudBox box, List<HudBox> existing) {
        for (HudBox other : existing) {
            if (box.overlaps(other)) {
                return true;
            }
        }
        return false;
    }
}
