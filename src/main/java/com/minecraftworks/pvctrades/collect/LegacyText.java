package com.minecraftworks.pvctrades.collect;

import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

/**
 * A run of a text component's style as the game's legacy {@code §} codes, which the shop feed's lore uses and the
 * website reads: a colour (a named one as its code, any other as Spigot's {@code §x} and six digit codes), then bold,
 * italic, underlined, strikethrough and obfuscated.
 */
public final class LegacyText {
    private static final String SECTION = "§";
    private static final List<String> NAMES = List.of(
            "black",
            "dark_blue",
            "dark_green",
            "dark_aqua",
            "dark_red",
            "dark_purple",
            "gold",
            "gray",
            "dark_gray",
            "blue",
            "green",
            "aqua",
            "red",
            "light_purple",
            "yellow",
            "white");
    private static final String CODES = "0123456789abcdef";
    private static final int HEX_LENGTH = 7;

    /**
     * The flags of a style.
     *
     * @param obfuscated scrambled letters ({@code §k})
     */
    public record Flags(boolean bold, boolean italic, boolean underlined, boolean strikethrough, boolean obfuscated) {
        public static final Flags NONE = new Flags(false, false, false, false, false);
    }

    private LegacyText() {}

    /**
     * The codes that start a run.
     *
     * @param color the run's colour as the game serializes it: a name ({@code dark_purple}) or {@code #RRGGBB};
     *     {@code null} for none
     * @return e.g. {@code §5§o}; empty for a run without style
     */
    public static String codes(@Nullable String color, Flags flags) {
        StringBuilder codes = new StringBuilder();
        if (color != null) {
            codes.append(colorCode(color));
        }
        append(codes, flags.bold(), 'l');
        append(codes, flags.italic(), 'o');
        append(codes, flags.underlined(), 'n');
        append(codes, flags.strikethrough(), 'm');
        append(codes, flags.obfuscated(), 'k');
        return codes.toString();
    }

    private static String colorCode(String color) {
        int named = NAMES.indexOf(color);
        if (named >= 0) {
            return SECTION + CODES.charAt(named);
        }
        if (color.length() != HEX_LENGTH || color.charAt(0) != '#') {
            return "";
        }
        StringBuilder hex = new StringBuilder(SECTION + "x");
        for (char digit : color.substring(1).toLowerCase(Locale.ROOT).toCharArray()) {
            hex.append(SECTION).append(digit);
        }
        return hex.toString();
    }

    private static void append(StringBuilder codes, boolean on, char code) {
        if (on) {
            codes.append(SECTION).append(code);
        }
    }
}
