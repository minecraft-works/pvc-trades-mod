package com.minecraftworks.pvctrades;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.minecraftworks.pvctrades.marker.PanelPosition;

class ModConfigTest {
    @Test
    void movesTheNamedPanelPositionOfOlderConfigsToTheSliders(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("pvctrades.json");
        Files.writeString(file, "{\"panelPosition\": \"TOP_RIGHT\", \"token\": \"account.secret\"}");

        ModConfig config = ModConfig.load(file);
        config.save();

        assertEquals(new PanelPosition(100, 0), config.panel());
        assertEquals("account.secret", config.pairedToken());
        String saved = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(saved.contains("panelPosition"), saved);
        assertEquals(new PanelPosition(100, 0), ModConfig.load(file).panel());
    }

    @Test
    void keepsThePanelOnTheScreen(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("pvctrades.json");
        Files.writeString(file, "{\"panelX\": 250, \"panelY\": -3}");

        assertEquals(new PanelPosition(100, 0), ModConfig.load(file).panel());
        assertEquals(
                PanelPosition.DEFAULT,
                ModConfig.load(dir.resolve("missing.json")).panel());
    }
}
