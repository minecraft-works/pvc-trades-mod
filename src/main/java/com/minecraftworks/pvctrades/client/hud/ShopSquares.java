package com.minecraftworks.pvctrades.client.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import com.minecraftworks.pvctrades.marker.LabelGroups;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
import com.minecraftworks.pvctrades.report.FoundShops;

/** The squares of admin shops and pointed-out shopkeepers, and where they are on the screen, to group overlapping ones. */
final class ShopSquares {
    /** Draws a marker's square with its top left corner at a point. */
    @FunctionalInterface
    interface Square {
        void draw(int x, int y);
    }

    private ShopSquares() {}

    /**
     * A found or pointed-out shop's square, with a light edge: black with stripes while only spotted, grey when empty,
     * black with trades.
     */
    static void draw(GuiGraphicsExtractor graphics, int x, int y, FoundShops.Kind kind) {
        switch (kind) {
            case SPOTTED ->
                Swatch.drawStriped(graphics, x, y, Swatch.SIZE, Palette.UNKNOWN_SHOP, Palette.SECONDARY, Palette.TEXT);
            case NO_OFFERS -> Swatch.draw(graphics, x, y, Swatch.SIZE, Palette.EMPTY_SHOP, Palette.TEXT);
            case TRADES -> Swatch.draw(graphics, x, y, Swatch.SIZE, Palette.UNKNOWN_SHOP, Palette.TEXT);
        }
    }

    /** Where a square is on the screen, to tell overlapping ones. */
    static LabelGroups.Box squareBox(ScreenPlacement placement, float scale) {
        double half = Swatch.SIZE * scale / 2.0;
        return new LabelGroups.Box(
                placement.x() - half, placement.y() - half, placement.x() + half, placement.y() + half);
    }

    /** A square, at the marker size, centred on its place on the screen. Returns the room it takes. */
    static HudBox drawAt(GuiGraphicsExtractor graphics, ScreenPlacement placement, Square square, float scale) {
        double size = Swatch.SIZE * scale;
        int left = (int) Math.round(placement.x() - size / 2.0);
        int top = (int) Math.round(placement.y() - size / 2.0);
        graphics.pose().pushMatrix();
        graphics.pose().translate(left, top);
        graphics.pose().scale(scale, scale);
        square.draw(0, 0);
        graphics.pose().popMatrix();
        int side = (int) Math.round(size);
        return new HudBox(left, top, left + side, top + side);
    }
}
