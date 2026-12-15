package com.minecraftworks.pvctrades.client.hud;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import com.minecraftworks.pvctrades.marker.TextFit;

/**
 * Lines of text on a translucent box: the route panel and the shop labels. The cells of lines with
 * several of them line up in columns, each as wide as its widest cell (an empty column is left out);
 * a line of one cell (a header) is as wide as it needs.
 */
final class TextTable {
    private static final int PADDING = 3;
    private static final int COLUMN_GAP = 4;

    /** A line: a square in a world's colour (none when 0), then its cells. */
    record Row(int square, List<Component> cells) {
        static Row text(Component text) {
            return new Row(0, List.of(text));
        }

        static Row text(String text, int color) {
            return text(TextTable.text(text, color));
        }

        int indent() {
            return square == 0 ? 0 : Swatch.SIZE + Swatch.GAP;
        }

        boolean inColumns() {
            return cells.size() > 1;
        }
    }

    private final List<Row> rows;
    private final List<Integer> starts;
    private final int width;
    private final int height;

    TextTable(List<Row> rows, Font font) {
        this.rows = List.copyOf(rows);
        List<Integer> widths = new ArrayList<>();
        for (Row row : rows) {
            if (row.inColumns()) {
                for (int i = 0; i < row.cells().size(); i++) {
                    int cell = font.width(row.cells().get(i));
                    if (i < widths.size()) {
                        widths.set(i, Math.max(widths.get(i), cell));
                    } else {
                        widths.add(cell);
                    }
                }
            }
        }
        List<Integer> columnStarts = new ArrayList<>();
        int x = 0;
        for (int column : widths) {
            columnStarts.add(x);
            if (column > 0) {
                x += column + COLUMN_GAP;
            }
        }
        this.starts = List.copyOf(columnStarts);
        int columns = Math.max(0, x - COLUMN_GAP);
        int widest = 0;
        for (Row row : rows) {
            widest = Math.max(
                    widest,
                    row.indent()
                            + (row.inColumns()
                                    ? columns
                                    : font.width(row.cells().getFirst())));
        }
        this.width = widest + 2 * PADDING;
        this.height = rows.size() * (font.lineHeight + 1) - 1 + 2 * PADDING;
    }

    /** Unscaled, padding included. */
    int width() {
        return width;
    }

    /** The scale, made smaller when the box would be wider than the screen at it. */
    float fitScale(float scale, int screenWidth, int margin) {
        return Math.min(scale, Math.max(1, screenWidth - 2 * margin) / (float) width);
    }

    int height() {
        return height;
    }

    /** Draws the box with its top left corner at the pose's origin. */
    void draw(GuiGraphicsExtractor graphics, Font font) {
        graphics.fill(0, 0, width, height, Palette.BACKGROUND);
        int y = PADDING;
        for (Row row : rows) {
            if (row.square() != 0) {
                Swatch.draw(graphics, PADDING, y + (font.lineHeight - 1 - Swatch.SIZE) / 2, Swatch.SIZE, row.square());
            }
            int x = PADDING + row.indent();
            if (row.inColumns()) {
                for (int i = 0; i < row.cells().size(); i++) {
                    graphics.text(font, row.cells().get(i), x + starts.get(i), y, Palette.TEXT, true);
                }
            } else {
                graphics.text(font, row.cells().getFirst(), x, y, Palette.TEXT, true);
            }
            y += font.lineHeight + 1;
        }
    }

    /** Text in a colour ({@link Palette}). */
    static MutableComponent text(String text, int argb) {
        // A style's colour has no alpha: the text takes it from the line
        return Component.literal(text).withColor(argb & 0xFFFFFF);
    }

    /** The side of a trade you get: bold. */
    static MutableComponent bold(String text, int argb) {
        return text(text, argb).withStyle(ChatFormatting.BOLD);
    }

    /** The text cut to {@code max} wide, ending in "…" ({@link TextFit}). */
    static String fit(String text, int max, Font font, boolean bold) {
        return TextFit.fit(
                text,
                max,
                part -> font.width(
                        bold ? Component.literal(part).withStyle(ChatFormatting.BOLD) : Component.literal(part)));
    }
}
