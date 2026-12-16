package com.minecraftworks.pvctrades.collect;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LegacyTextTest {
    @Test
    void aStylesRunIsTheGamesLegacyCodes() {
        assertEquals("§5", LegacyText.codes("dark_purple", LegacyText.Flags.NONE));
        assertEquals(
                "§x§f§f§a§a§0§0§l§k",
                LegacyText.codes("#FFAA00", new LegacyText.Flags(true, false, false, false, true)));
        assertEquals("§o§n§m", LegacyText.codes(null, new LegacyText.Flags(false, true, true, true, false)));
        assertEquals("", LegacyText.codes("not a colour", LegacyText.Flags.NONE));
    }
}
