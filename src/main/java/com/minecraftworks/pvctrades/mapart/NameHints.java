package com.minecraftworks.pvctrades.mapart;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * Where a map's name says it goes in a larger picture: "Napoleon 1_0", "BIF Logo TR", "Castle top left",
 * "Mural r2c3". A name without such an ending ("Sunset", "Story 1/4", "Part 2 of 4": the shape is unknown) says
 * nothing.
 */
public final class NameHints {
    /** How the ending names the place. */
    public enum Scheme {
        /** Corners and edges: top, middle, bottom by left, centre, right ({@code TL}, {@code MC}, "top left"). */
        GRID,
        /** Two numbers, column then row: {@code 1_0}, {@code 1-0}, {@code (1,0)}, {@code 1,0}. */
        NUMBERS,
        /** Row then column, said so: {@code r1c2}, "row 1 col 2". */
        ROW_COLUMN
    }

    /**
     * A map's place by its name.
     *
     * @param base the name before the ending, as written (trimmed)
     * @param column for {@link Scheme#GRID} 0 left, 1 centre, 2 right; else the number
     * @param row for {@link Scheme#GRID} 0 top, 1 middle, 2 bottom; else the number
     */
    public record Hint(String base, Scheme scheme, int column, int row) {
        /** The key of the maps that belong together: the base name in lower case, and the scheme. */
        public String group() {
            return base.toLowerCase(Locale.ROOT) + "\n" + scheme;
        }
    }

    private static final String SEPARATOR = "[\\s_-]+";
    private static final Pattern NUMBERS =
            Pattern.compile("^(.*?\\S)" + SEPARATOR + "\\(?\\s*(\\d{1,2})\\s*[,_-]\\s*(\\d{1,2})\\s*\\)?$");
    private static final Pattern NUMBERS_BARE =
            Pattern.compile("^(.*?\\S)\\s*\\(\\s*(\\d{1,2})\\s*,\\s*(\\d{1,2})\\s*\\)$");
    private static final Pattern ROW_COLUMN = Pattern.compile(
            "^(.*?\\S)" + SEPARATOR + "(?:r|row\\s*)(\\d{1,2})\\s*,?\\s*(?:c|col|column\\s*)\\s*(\\d{1,2})$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LETTERS =
            Pattern.compile("^(.*?\\S)" + SEPARATOR + "([TMBC][LCMR]|C)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORDS = Pattern.compile(
            "^(.*?\\S)" + SEPARATOR
                    + "(top|middle|mid|center|centre|bottom)(?:" + SEPARATOR
                    + "(left|middle|mid|center|centre|right))?$",
            Pattern.CASE_INSENSITIVE);
    private static final Map<String, Integer> ROWS = Map.of(
            "T", 0, "M", 1, "C", 1, "B", 2, "TOP", 0, "MIDDLE", 1, "MID", 1, "CENTER", 1, "CENTRE", 1, "BOTTOM", 2);
    private static final Map<String, Integer> COLUMNS = Map.of(
            "L", 0, "C", 1, "M", 1, "R", 2, "LEFT", 0, "MIDDLE", 1, "MID", 1, "CENTER", 1, "CENTRE", 1, "RIGHT", 2);

    private NameHints() {}

    /** Where a name says its map goes; {@code null} when it says nothing. */
    public static @Nullable Hint of(String name) {
        String text = name.strip();
        Matcher matcher = ROW_COLUMN.matcher(text);
        if (matcher.matches()) {
            return hint(matcher.group(1), Scheme.ROW_COLUMN, matcher.group(3), matcher.group(2));
        }
        matcher = NUMBERS.matcher(text);
        if (!matcher.matches()) {
            matcher = NUMBERS_BARE.matcher(text);
        }
        if (matcher.matches()) {
            return hint(matcher.group(1), Scheme.NUMBERS, matcher.group(2), matcher.group(3));
        }
        matcher = LETTERS.matcher(text);
        if (matcher.matches()) {
            String code = matcher.group(2).toUpperCase(Locale.ROOT);
            if (code.equals("C")) {
                return grid(matcher.group(1), 1, 1);
            }
            return grid(
                    matcher.group(1),
                    COLUMNS.getOrDefault(code.substring(1), 1),
                    ROWS.getOrDefault(code.substring(0, 1), 1));
        }
        matcher = WORDS.matcher(text);
        if (matcher.matches()) {
            String row = matcher.group(2).toUpperCase(Locale.ROOT);
            @Nullable String column = matcher.group(3);
            // "Castle center" is the middle of both; "Castle top" the top middle
            int across = column == null ? 1 : COLUMNS.getOrDefault(column.toUpperCase(Locale.ROOT), 1);
            return grid(matcher.group(1), across, ROWS.getOrDefault(row, 1));
        }
        return null;
    }

    private static Hint grid(String base, int column, int row) {
        return new Hint(base.strip(), Scheme.GRID, column, row);
    }

    private static Hint hint(String base, Scheme scheme, String column, String row) {
        return new Hint(base.strip(), scheme, Integer.parseInt(column), Integer.parseInt(row));
    }
}
