package com.minecraftworks.pvctrades;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.bookmark.Bookmark;
import com.minecraftworks.pvctrades.collect.CollectableQueue;
import com.minecraftworks.pvctrades.collect.SeenItem;
import com.minecraftworks.pvctrades.collect.ServerItems;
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
import com.minecraftworks.pvctrades.sync.Travel;

/**
 * The numbers the mod shares with the website and the Workers are those of the web repository's
 * {@code docs/contracts/constants.json} (ADR-051 there): a change there is a change of both programs.
 */
class ContractConstantsTest {
    private static final long MS_PER_SECOND = 1_000;
    private static final String TRAVEL_MODES = "PRESENCE_TRAVEL_MODES";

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
        assertEquals(limits.get("MAX_BOOKMARK_LABEL_CHARS").getAsInt(), Bookmark.MAX_LABEL_CHARS);
        assertEquals(constants.get("BOOKMARK_NEAR_DISTANCE").getAsInt(), Bookmark.NEAR_DISTANCE);
        assertEquals(constants.get("SHOP_DEALS_VERSION").getAsInt(), ShopDeals.VERSION);
    }

    @Test
    void theTravelModesAreTheWebsitesInItsOrder() {
        // Until the web's constants.json with PRESENCE_TRAVEL_MODES is copied, the list of the agreed contract
        @Nullable JsonArray copied = constants.has(TRAVEL_MODES)
                ? constants.getAsJsonArray(TRAVEL_MODES)
                : limits.has(TRAVEL_MODES) ? limits.getAsJsonArray(TRAVEL_MODES) : null;
        List<String> expected = copied == null
                ? List.of("walk", "swim", "elytra", "boat", "minecart", "horse", "ride")
                : copied.asList().stream().map(JsonElement::getAsString).toList();
        assertEquals(expected, Arrays.stream(Travel.values()).map(Travel::id).toList());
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

    @Test
    void theServersItemsAreTheWebsitesAndKeepWithinItsLimits() {
        JsonObject rules = constants.getAsJsonObject("SERVER_ITEM_RULES");
        JsonObject levels = rules.getAsJsonObject("MAX_LEVELS");
        assertEquals(levels.keySet(), ServerItems.MAX_LEVELS.keySet());
        levels.entrySet()
                .forEach(level -> assertEquals(
                        level.getValue().getAsInt(), ServerItems.MAX_LEVELS.get(level.getKey()), level.getKey()));
        assertEquals(strings(rules, "GEAR_TYPES"), ServerItems.GEAR_TYPES);
        assertEquals(strings(rules, "GEAR_ENDINGS"), ServerItems.GEAR_ENDINGS);
        assertEquals(strings(rules, "ENCHANTABLE_TYPES"), ServerItems.ENCHANTABLE_TYPES);
        assertEquals(strings(rules, "ENCHANTABLE_ENDINGS"), ServerItems.ENCHANTABLE_ENDINGS);
        assertEquals(strings(rules, "RARE_TYPES"), ServerItems.RARE_TYPES);
        assertEquals(strings(rules, "POTION_TYPES"), ServerItems.POTION_TYPES);
        assertEquals(strings(rules, "LEFT_OUT_TYPES"), ServerItems.LEFT_OUT_TYPES);
        assertEquals(strings(rules, "LEFT_OUT_ENDINGS"), ServerItems.LEFT_OUT_ENDINGS);

        assertEquals(limits.get("MAX_COLLECTABLES_PER_REPORT").getAsInt(), CollectableQueue.MAX_PER_REQUEST);
        assertEquals(limits.get("MAX_LORE_LINES").getAsInt(), SeenItem.MAX_LORE_LINES);
        assertEquals(limits.get("MAX_LORE_LINE_CHARS").getAsInt(), SeenItem.MAX_LORE_CHARS);
        assertEquals(limits.get("MAX_EFFECTS").getAsInt(), SeenItem.MAX_EFFECTS);
        assertEquals(limits.get("MAX_COLLECTABLES_BYTES").getAsInt(), CollectableQueue.MAX_BYTES);
    }

    private static List<String> strings(JsonObject object, String key) {
        return object.getAsJsonArray(key).asList().stream()
                .map(JsonElement::getAsString)
                .toList();
    }
}
