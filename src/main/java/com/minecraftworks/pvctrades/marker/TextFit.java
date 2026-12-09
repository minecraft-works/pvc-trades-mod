package com.minecraftworks.pvctrades.marker;

import java.util.function.ToIntFunction;

/** Text cut to a width on the screen, ending in "…" when it does not fit. */
public final class TextFit {
    public static final String ELLIPSIS = "…";

    private TextFit() {}

    /**
     * The text, or as much of it as fits with "…" after it.
     *
     * @param max   the widest it may be
     * @param width the width of a text on the screen
     */
    public static String fit(String text, int max, ToIntFunction<String> width) {
        if (width.applyAsInt(text) <= max) {
            return text;
        }
        int end = text.length();
        String cut;
        do {
            end--;
            if (end > 0 && Character.isLowSurrogate(text.charAt(end))) {
                end--;
            }
            cut = text.substring(0, Math.max(0, end)).stripTrailing() + ELLIPSIS;
        } while (end > 0 && width.applyAsInt(cut) > max);
        return cut;
    }
}
