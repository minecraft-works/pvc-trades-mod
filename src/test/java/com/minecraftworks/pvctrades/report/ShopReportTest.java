package com.minecraftworks.pvctrades.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.Contracts;
import com.minecraftworks.pvctrades.Examples;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;

class ShopReportTest {
    private static final ShopReport.Item TICKETS = new ShopReport.Item(
            "PAPER",
            "Inactivity Ticket",
            List.of(
                    "This is a ticket that is given",
                    "every 30 Minutes of AFK time.",
                    "Use it to buy bigger inactivity",
                    "certificates at spawn."),
            Map.of("minecraft:efficiency", 1),
            64);
    private static final ShopReport.Item CERTIFICATE = new ShopReport.Item(
            "BOOK",
            "Playtime Certificate",
            List.of(
                    "This is a certificate that",
                    "is given every 8 Hours of Playtime.",
                    "Use it to buy a claim block at the spawn."),
            Map.of("minecraft:efficiency", 1),
            1);
    private static final ShopReport.Item DIRT = new ShopReport.Item("DIRT", "", List.of(), Map.of(), 1);

    private static ShopReport megatron() {
        return new ShopReport(
                "Megatron",
                -356,
                99,
                54,
                Position.OVERWORLD,
                List.of(
                        new ShopReport.Trade(List.of(TICKETS), CERTIFICATE),
                        new ShopReport.Trade(
                                List.of(CERTIFICATE),
                                new ShopReport.Item(
                                        TICKETS.type(), TICKETS.name(), TICKETS.lore(), TICKETS.enchant(), 8))));
    }

    @Test
    void writesTheProtocolsExample() {
        assertEquals(Examples.json("http-shop"), megatron().toJson());
        Contracts.assertValid("reported-shop", megatron().toJson());
        assertEquals("Megatron (2 trades)", megatron().describe());
    }

    @Test
    void leavesOutTradesWithoutACostAndKeepsWithinTheLimits() {
        ShopReport.Item huge = new ShopReport.Item(
                "STONE", "n".repeat(300), List.of("l".repeat(300)), Map.of("minecraft:sharpness", 1000), 5000);
        ShopReport report = new ShopReport(
                "  " + "s".repeat(80) + " ",
                1,
                400,
                2,
                Position.NETHER,
                List.of(new ShopReport.Trade(List.of(), DIRT), new ShopReport.Trade(List.of(huge, DIRT, DIRT), huge)));

        JsonObject json = report.toJson();
        JsonObject trade = json.getAsJsonArray("trades").get(0).getAsJsonObject();
        JsonObject result = trade.getAsJsonObject("result");

        assertEquals(64, json.get("name").getAsString().length());
        assertEquals(320, json.get("y").getAsInt());
        assertEquals(1, json.getAsJsonArray("trades").size());
        assertEquals(2, trade.getAsJsonArray("costs").size());
        assertEquals(128, result.get("name").getAsString().length());
        assertEquals(256, result.getAsJsonArray("lore").get(0).getAsString().length());
        assertEquals(
                255,
                result.getAsJsonObject("enchant").get("minecraft:sharpness").getAsInt());
        assertEquals(999, result.get("amount").getAsInt());
        assertFalse(trade.getAsJsonArray("costs").get(1).getAsJsonObject().has("lore"));
        assertEquals("s".repeat(80) + " (1 trade)", report.describe());
        Contracts.assertValid("reported-shop", json);
    }

    @Test
    void keepsTheBodyWithinTheWorkersLimitBySendingFewerTrades() {
        List<String> lore = List.of("x".repeat(256), "y".repeat(256), "z".repeat(256));
        ShopReport.Item heavy = new ShopReport.Item("BOOK", "Certificate", lore, Map.of(), 1);
        ShopReport many = new ShopReport(
                "Big",
                0,
                64,
                0,
                Position.OVERWORLD,
                Collections.nCopies(40, new ShopReport.Trade(List.of(heavy), heavy)));
        ShopReport.Item huge =
                new ShopReport.Item("BOOK", "Huge", Collections.nCopies(16, "é".repeat(256)), Map.of(), 1);
        ShopReport one = new ShopReport(
                "One", 0, 64, 0, Position.OVERWORLD, List.of(new ShopReport.Trade(List.of(huge, huge), huge)));

        int sent = many.toJson().getAsJsonArray("trades").size();
        JsonObject lone = one.toJson().getAsJsonArray("trades").get(0).getAsJsonObject();

        int limit = Contracts.constants()
                .getAsJsonObject("SYNC_LIMITS")
                .get("MAX_MESSAGE_BYTES")
                .getAsInt();
        assertTrue(many.toJson().toString().getBytes(StandardCharsets.UTF_8).length <= limit);
        Contracts.assertValid("reported-shop", many.toJson());
        Contracts.assertValid("reported-shop", one.toJson());
        assertTrue(sent > 1 && sent < 40);
        assertEquals("Big (" + sent + " trades)", many.describe());
        assertFalse(lone.getAsJsonObject("result").has("lore"));
        assertEquals("Huge", lone.getAsJsonObject("result").get("name").getAsString());
    }

    @Test
    void isCompleteWithANameAndATradeWithACost() {
        assertTrue(megatron().isComplete());
        assertFalse(new ShopReport(" ", 0, 64, 0, Position.OVERWORLD, megatron().trades()).isComplete());
        assertFalse(
                new ShopReport("Empty", 0, 64, 0, Position.OVERWORLD, List.of(new ShopReport.Trade(List.of(), DIRT)))
                        .isComplete());
    }

    @Test
    void writesItemTypesAsTheFeedDoes() {
        assertEquals("PAPER", ShopReport.itemType("minecraft:paper"));
        assertEquals("DIAMOND_BLOCK", ShopReport.itemType("diamond_block"));
        assertEquals("CUSTOM_ITEM_2", ShopReport.itemType("mod:custom/item.2"));
    }

    @Test
    void aShopIsListedWhenTheShopDealsHaveOneWithinABlockOrTwo() {
        List<ShopDeals.Shop> shops =
                List.of(new ShopDeals.Shop(new Position(-355, 98, 54, Position.OVERWORLD), "Bimbus", null, List.of()));

        assertTrue(ShopReport.isListed(shops, new Position(-356, 100, 55, Position.OVERWORLD)));
        assertFalse(ShopReport.isListed(shops, new Position(-353, 98, 54, Position.OVERWORLD)));
        assertFalse(ShopReport.isListed(shops, new Position(-355, 102, 54, Position.OVERWORLD)));
        assertFalse(ShopReport.isListed(shops, new Position(-355, 98, 54, Position.NETHER)));
    }
}
