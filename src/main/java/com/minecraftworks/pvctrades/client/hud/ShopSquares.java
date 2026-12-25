package com.minecraftworks.pvctrades.client.hud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import com.minecraftworks.pvctrades.marker.LabelGroups;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
import com.minecraftworks.pvctrades.report.FoundShops;

/** The squares of found and pointed-out shops, and the room their markers take, to group overlapping ones. */
final class ShopSquares {
    /** Room a group's count ("+N") takes after a label. */
    private static final String GROUP_ROOM = " +9";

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

    /** Where a marker's square and text are on the screen, with room for a "+N", to tell overlapping ones. */
    static LabelGroups.Box labelBox(ScreenPlacement placement, String text, Font font, float scale) {
        double left = placement.x() - Swatch.SIZE * scale / 2.0;
        double width = (Swatch.SIZE + Swatch.GAP + font.width(text + GROUP_ROOM)) * scale;
        double height = font.lineHeight * scale;
        double top = placement.y() - height / 2.0;
        return new LabelGroups.Box(left, top, left + width, top + height);
    }
}
