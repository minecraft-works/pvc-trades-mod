package com.minecraftworks.pvctrades.mapart;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.route.Position;

class MapArtBundleReportTest {
    private static final Position SHOP = new Position(-71, 51, 50, Position.OVERWORLD);

    @Test
    void writesTheExample() {
        MapArtBundleReport report = MapArtBundleReport.of(
                SHOP,
                List.of(
                        new MapArtBundleReport.Bundle("BUNDLE", "Garden", 4),
                        new MapArtBundleReport.Bundle("RED_BUNDLE", "Long Cat", 3)));

        assertEquals(Examples.json("http-map-art-bundles"), report.toJson());
        Contracts.assertValid("map-art-bundles", report.toJson());
    }

    @Test
    void keepsWithinTheProtocolsLimits() {
        List<MapArtBundleReport.Bundle> offered = new ArrayList<>();
        offered.add(new MapArtBundleReport.Bundle("RED_BUNDLE", "n".repeat(200), 99));
        offered.add(new MapArtBundleReport.Bundle("BUNDLE", "", 0));
        offered.add(new MapArtBundleReport.Bundle("ELYTRA", "", 1));
        for (int i = 0; i < 70; i++) {
            offered.add(new MapArtBundleReport.Bundle("BUNDLE", "Garden " + i, 2));
        }

        MapArtBundleReport report = MapArtBundleReport.of(new Position(-70.5, 400, 50.9, Position.NETHER), offered);

        assertEquals(MapArtBundleReport.MAX_BUNDLES, report.bundles().size());
        MapArtBundleReport.Bundle first = report.bundles().getFirst();
        assertEquals(MapArtBundleReport.MAX_NAME, first.name().length());
        assertEquals(Link.MAX_PARTS, first.maps());
        assertEquals("Garden 0", report.bundles().get(1).name());
        assertEquals("-71/320/50/the_nether", report.shopKey());
        Contracts.assertValid("map-art-bundles", report.toJson());
    }

    @Test
    void sendsEachTypeAndNameOnceTheFirst() {
        MapArtBundleReport report = MapArtBundleReport.of(
                SHOP,
                List.of(
                        new MapArtBundleReport.Bundle("BUNDLE", "Garden", 4),
                        new MapArtBundleReport.Bundle("RED_BUNDLE", "Garden", 2),
                        new MapArtBundleReport.Bundle("BUNDLE", "Garden", 3),
                        new MapArtBundleReport.Bundle("BUNDLE", "", 1)));

        assertEquals(
                List.of(
                        new MapArtBundleReport.Bundle("BUNDLE", "Garden", 4),
                        new MapArtBundleReport.Bundle("RED_BUNDLE", "Garden", 2),
                        new MapArtBundleReport.Bundle("BUNDLE", "", 1)),
                report.bundles());
        assertTrue(MapArtBundleReport.of(SHOP, List.of()).isEmpty());
    }
}
