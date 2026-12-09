package com.minecraftworks.pvctrades.marker;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TextFitTest {
    /** Every character 6 wide, as most of the game's font. */
    private static int width(String text) {
        return text.codePointCount(0, text.length()) * 6;
    }

    @Test
    void keepsATextThatFits() {
        assertEquals("Money Talks", TextFit.fit("Money Talks", 66, TextFitTest::width));
    }

    @Test
    void cutsALongTextWithAnEllipsis() {
        assertEquals("Spring Clea…", TextFit.fit("Spring Cleaning", 72, TextFitTest::width));
        // No space before the ellipsis
        assertEquals("Spring…", TextFit.fit("Spring Cleaning", 48, TextFitTest::width));
    }

    @Test
    void neverSplitsACharacterInTwo() {
        assertEquals("ab…", TextFit.fit("ab\uD83D\uDC8Ecd", 18, TextFitTest::width));
    }

    @Test
    void leavesOnlyTheEllipsisWhenNothingFits() {
        assertEquals("…", TextFit.fit("Diamond", 2, TextFitTest::width));
    }
}
