package com.minecraftworks.pvctrades.client.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** A small square in a world's colour: the route marker, and the panel's bullets. */
final class Swatch {
    /** Side of the square, in GUI pixels at 100 %. */
    static final int SIZE = 7;
    /** Room between the square and the text after it. */
    static final int GAP = 3;
    /** A dark edge, so the square shows on snow and sky as on stone. */
    private static final int EDGE = 0xC0000000;
    /** A striped square's stripes: every third diagonal. */
    private static final int STRIPE_EVERY = 3;

    private Swatch() {}

    /** Draws the square with its top left corner at x, y. */
    static void draw(GuiGraphicsExtractor graphics, int x, int y, int size, int colour) {
        draw(graphics, x, y, size, colour, EDGE);
    }

    /** Draws the square with an edge of another colour: a light one, for a dark square. */
    static void draw(GuiGraphicsExtractor graphics, int x, int y, int size, int colour, int edge) {
        graphics.fill(x, y, x + size, y + size, edge);
        graphics.fill(x + 1, y + 1, x + size - 1, y + size - 1, colour);
    }

    /** Draws the square with diagonal stripes of another colour inside its edge. */
    static void drawStriped(GuiGraphicsExtractor graphics, int x, int y, int size, int colour, int stripe, int edge) {
        draw(graphics, x, y, size, colour, edge);
        for (int row = 1; row < size - 1; row++) {
            for (int column = 1; column < size - 1; column++) {
                if ((row + column) % STRIPE_EVERY == 0) {
                    graphics.fill(x + column, y + row, x + column + 1, y + row + 1, stripe);
                }
            }
        }
    }
}
