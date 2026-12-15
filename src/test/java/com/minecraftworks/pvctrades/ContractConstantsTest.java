package com.minecraftworks.pvctrades;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtBundleReport;
import com.minecraftworks.pvctrades.mapart.MapPlace;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.mapart.PlaceQueue;
import com.minecraftworks.pvctrades.mapart.RequestPacer;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.route.ArrivalTimer;
import com.minecraftworks.pvctrades.route.RoutePlanner;
import com.minecraftworks.pvctrades.sync.PresenceThrottle;
import com.minecraftworks.pvctrades.sync.SyncSession;

/**
 * The numbers the mod shares with the website and the Workers are those of the web repository's
 * {@code docs/contracts/constants.json} (ADR-051 there): a change there is a change of both programs.
 */
class ContractConstantsTest {
    private static final long MS_PER_SECOND = 1_000;

    private final JsonObject constants = Contracts.constants();
    private final JsonObject limits = constants.getAsJsonObject("SYNC_LIMITS");

    @Test
    void arrivalIsTheWebsitesRule() {
        assertEquals(constants.get("ARRIVAL_DISTANCE").getAsDouble(), RoutePlanner.ARRIVAL_DISTANCE);
        assertEquals(constants.get("ARRIVAL_DWELL_MS").getAsLong(), ArrivalTimer.DWELL_MS);
    }

    @Test
    void theSyncProtocolsVersionAndLimits() {
        assertEquals(constants.get("SYNC_PROTOCOL_VERSION").getAsInt(), SyncSession.PROTOCOL_VERSION);
        assertEquals(limits.get("PRESENCE_MIN_INTERVAL_MS").getAsLong(), PresenceThrottle.MIN_INTERVAL_MS);
        assertEquals(limits.get("MAX_PLAYER_CHARS").getAsInt(), PresenceThrottle.MAX_PLAYER_CHARS);
        assertEquals(constants.get("SHOP_DEALS_VERSION").getAsInt(), ShopDeals.VERSION);
    }

    @Test
    void reportsKeepWithinTheWorkersLimits() {
        assertEquals(limits.get("MAX_SHOP_TRADES").getAsInt(), ShopReport.MAX_TRADES);
        assertEquals(limits.get("MAX_BUNDLE_MAPS").getAsInt(), Link.MAX_PARTS);
        assertEquals(limits.get("MAX_PIECE_SIDE").getAsInt(), Piece.MAX_SIDE);
        assertEquals(limits.get("MAX_SEEN_PLACES").getAsInt(), PlaceQueue.MAX_PER_REQUEST);
        assertEquals(limits.get("PLACE_NEAR_BLOCKS").getAsInt(), MapPlace.NEAR_BLOCKS);
        JsonObject bundles = JsonParser.parseString(Contracts.text("map-art-bundles.schema.json"))
                .getAsJsonObject()
                .getAsJsonObject("properties")
                .getAsJsonObject("bundles");
        assertEquals(bundles.get("maxItems").getAsInt(), MapArtBundleReport.MAX_BUNDLES);
    }

    @Test
    void deviceNamesAreCutToTheWorkersLimit() {
        assertEquals(limits.get("MAX_DEVICE_NAME_CHARS").getAsInt(), PvcTradesClient.DEVICE_NAME_MAX);
    }

    @Test
    void mapArtRequestsArePacedWithinTheWorkersRateLimit() {
        JsonObject pacing = constants.getAsJsonObject("MAP_ART_PACING");
        assertEquals(pacing.get("REQUEST_GAP_MS").getAsLong(), RequestPacer.GAP_MS);
        assertEquals(pacing.get("RATE_LIMITED_WAIT_MS").getAsLong(), RequestPacer.TOO_MANY_WAIT_MS);

        JsonObject rate = constants.getAsJsonObject("RATE_LIMITS").getAsJsonObject("MAP_ART");
        long period = rate.get("periodSeconds").getAsLong() * MS_PER_SECOND;
        assertTrue(period / RequestPacer.GAP_MS <= rate.get("limit").getAsLong(), "more requests than the limit");
        assertTrue(RequestPacer.TOO_MANY_WAIT_MS >= period, "a 429 waits less than the limit's period");
    }
}
