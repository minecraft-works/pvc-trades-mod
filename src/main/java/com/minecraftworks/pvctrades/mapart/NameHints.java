package com.minecraftworks.pvctrades.mapart;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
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

    /** Between a name and its place: spaces, "_", "-", or a colon ("RickMap: Bottom Left"). */
    private static final String SEPARATOR = "[\\s_:-]+";
    /** A name before its place, or nothing ("Top_left" alone). */
    private static final String BASE = "^(?:(.*?\\S)" + SEPARATOR + ")?";

    private static final String TWO_NUMBERS = "\\(?\\s*(\\d{1,2})\\s*[,_-]\\s*(\\d{1,2})\\s*\\)?";
    private static final String ROW_THEN_COLUMN = "(?:r|row\\s*)(\\d{1,2})\\s*,?\\s*(?:c|col|column\\s*)\\s*(\\d{1,2})";
    private static final Pattern NUMBERS = Pattern.compile(BASE + TWO_NUMBERS + "$");
    private static final Pattern NUMBERS_BARE =
            Pattern.compile("^(.*?\\S)\\s*\\(\\s*(\\d{1,2})\\s*,\\s*(\\d{1,2})\\s*\\)$");
    /** The place first: "0-1 MOON GALAXY", "(2,1) Mural". */
    private static final Pattern NUMBERS_FIRST = Pattern.compile("^" + TWO_NUMBERS + SEPARATOR + "(.*\\S)$");

    private static final Pattern ROW_COLUMN = Pattern.compile(BASE + ROW_THEN_COLUMN + "$", Pattern.CASE_INSENSITIVE);
    private static final Pattern ROW_COLUMN_FIRST =
            Pattern.compile("^" + ROW_THEN_COLUMN + SEPARATOR + "(.*\\S)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LETTERS = Pattern.compile(BASE + "([TMBC][LCMR])$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CENTRE_LETTER =
            Pattern.compile("^(.*?\\S)" + SEPARATOR + "(C)$", Pattern.CASE_INSENSITIVE);
    private static final String PLACE_WORDS =
            "(top|middle|mid|center|centre|bottom|bot)(?:" + SEPARATOR + "(left|middle|mid|center|centre|right))?$";
    /** Only words of a place: "bottom center" is the bottom's middle, not the centre of something named "bottom". */
    private static final Pattern WORDS_ALONE = Pattern.compile("^()" + PLACE_WORDS, Pattern.CASE_INSENSITIVE);

    private static final Pattern WORDS = Pattern.compile(BASE + PLACE_WORDS, Pattern.CASE_INSENSITIVE);
    /** A number in a series, not a place: "Beast (2)", "TCU Logo 1", "Choso and Yuji 1/2", "Part 2 of 4". */
    private static final Pattern SEQUENCE = Pattern.compile(
            "\\s*(?:\\(\\s*\\d{1,3}\\s*\\)|#?\\d{1,3}(?:\\s*(?:/|of)\\s*\\d{1,3})?)$", Pattern.CASE_INSENSITIVE);

    private static final Map<String, Integer> ROWS = Map.ofEntries(
            Map.entry("T", 0),
            Map.entry("M", 1),
            Map.entry("C", 1),
            Map.entry("B", 2),
            Map.entry("TOP", 0),
            Map.entry("MIDDLE", 1),
            Map.entry("MID", 1),
            Map.entry("CENTER", 1),
            Map.entry("CENTRE", 1),
            Map.entry("BOTTOM", 2),
            Map.entry("BOT", 2));
    private static final Map<String, Integer> COLUMNS = Map.of(
            "L", 0, "C", 1, "M", 1, "R", 2, "LEFT", 0, "MIDDLE", 1, "MID", 1, "CENTER", 1, "CENTRE", 1, "RIGHT", 2);

    /** Names read, with what they say (any thread: the map art list reads names too). */
    private static final Map<String, Optional<Hint>> READ = new ConcurrentHashMap<>();
    /** Names kept read: as many as the pictures a cache keeps. */
    static final int MAX_READ = MapArtCache.MAX_PICTURES;

    private NameHints() {}

    /**
     * Whether two neighbours' names make them one series: both unnamed, or named alike once their places and
     * sequence numbers are left out ("Gay Fiery Raccoon 0_0" and "Gay Fiery Raccoon 1_0", "Choso and Yuji 1/2" and
     * "2/2", "Top_left" and "Mid_right"), in any case.
     */
    public static boolean sameSeries(String first, String second) {
        boolean firstNamed = !first.isBlank();
        boolean secondNamed = !second.isBlank();
        if (firstNamed != secondNamed) {
            return false;
        }
        return !firstNamed || series(first).equals(series(second));
    }

    /** A name without its place and sequence number, in lower case: what the maps of one picture share. */
    public static String series(String name) {
        Hint hint = of(name);
        String base = hint == null ? name.strip() : hint.base();
        String series = SEQUENCE.matcher(base).replaceFirst("").strip();
        // A name that is only a number ("2") stays itself; only a place ("Top_left") is the empty series
        return (series.isEmpty() && hint == null ? base : series).toLowerCase(Locale.ROOT);
    }

    /**
     * Where a name says its map goes; {@code null} when it says nothing. Read once per name: a look at the names reads
     * every picture's (thousands, each through a dozen patterns), and the names rarely change.
     */
    public static @Nullable Hint of(String name) {
        if (READ.size() > MAX_READ) {
            READ.clear();
        }
        return READ.computeIfAbsent(name, key -> Optional.ofNullable(read(key))).orElse(null);
    }

    private static @Nullable Hint read(String name) {
        String text = name.strip();
        Matcher matcher = ROW_COLUMN.matcher(text);
        if (matcher.matches()) {
            return hint(matcher.group(1), Scheme.ROW_COLUMN, matcher.group(3), matcher.group(2));
        }
        matcher = ROW_COLUMN_FIRST.matcher(text);
        if (matcher.matches()) {
            return hint(matcher.group(3), Scheme.ROW_COLUMN, matcher.group(2), matcher.group(1));
        }
        matcher = NUMBERS.matcher(text);
        if (!matcher.matches()) {
            matcher = NUMBERS_BARE.matcher(text);
        }
        if (matcher.matches()) {
            return hint(matcher.group(1), Scheme.NUMBERS, matcher.group(2), matcher.group(3));
        }
        matcher = NUMBERS_FIRST.matcher(text);
        if (matcher.matches()) {
            return hint(matcher.group(3), Scheme.NUMBERS, matcher.group(1), matcher.group(2));
        }
        matcher = CENTRE_LETTER.matcher(text);
        if (matcher.matches()) {
            return grid(matcher.group(1), 1, 1);
        }
        matcher = LETTERS.matcher(text);
        if (matcher.matches()) {
            String code = matcher.group(2).toUpperCase(Locale.ROOT);
            return grid(
                    matcher.group(1),
                    COLUMNS.getOrDefault(code.substring(1), 1),
                    ROWS.getOrDefault(code.substring(0, 1), 1));
        }
        matcher = WORDS_ALONE.matcher(text);
        if (!matcher.matches()) {
            matcher = WORDS.matcher(text);
        }
        if (matcher.matches()) {
            String row = matcher.group(2).toUpperCase(Locale.ROOT);
            @Nullable String column = matcher.group(3);
            // "Castle center" is the middle of both; "Castle top" the top middle
            int across = column == null ? 1 : COLUMNS.getOrDefault(column.toUpperCase(Locale.ROOT), 1);
            return grid(matcher.group(1), across, ROWS.getOrDefault(row, 1));
        }
        return null;
    }

    private static Hint grid(@Nullable String base, int column, int row) {
        return new Hint(base == null ? "" : base.strip(), Scheme.GRID, column, row);
    }

    private static Hint hint(@Nullable String base, Scheme scheme, String column, String row) {
        return new Hint(base == null ? "" : base.strip(), scheme, Integer.parseInt(column), Integer.parseInt(row));
    }
}
