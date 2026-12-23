package com.minecraftworks.pvctrades.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.deals.KnownShops;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;

class UnknownShopkeepersTest {
    private static final Position MEGATRON = new Position(-356, 99, 54, Position.OVERWORLD);

    @Test
    void pointsOutAMobWithoutAiWhereNoShopIsKnownNamedOrNot() {
        UnknownShopkeepers unknown = new UnknownShopkeepers();

        assertTrue(unknown.isUnknown("Megatron", true, MEGATRON, KnownShops.NONE));
        assertTrue(unknown.isUnknown(null, true, MEGATRON, KnownShops.NONE));
        assertTrue(unknown.isUnknown(" ", true, MEGATRON, KnownShops.NONE));
        assertFalse(unknown.isUnknown("Megatron", false, MEGATRON, KnownShops.NONE));
        assertFalse(unknown.isUnknown(null, false, MEGATRON, KnownShops.NONE));
    }

    @Test
    void leavesOutKnownShopsTheClosedOnesToo() {
        KnownShops known = new KnownShops(new ShopDeals(1, List.of(), List.of(MEGATRON)));

        assertFalse(new UnknownShopkeepers().isUnknown("Megatron", true, MEGATRON, known));
    }

    @Test
    void leavesOutVillagersFrozenByTheServersOptimisation() {
        UnknownShopkeepers unknown = new UnknownShopkeepers();

        assertFalse(unknown.isUnknown("Lobotomite", true, MEGATRON, KnownShops.NONE));
        assertFalse(unknown.isUnknown(" lobotomite ", true, MEGATRON, KnownShops.NONE));
        assertTrue(unknown.isUnknown("Lobotomite shop", true, MEGATRON, KnownShops.NONE));
    }

    @Test
    void saysWhyAMobIsOrIsNotPointedOut() {
        UnknownShopkeepers unknown = new UnknownShopkeepers();
        KnownShops known = new KnownShops(new ShopDeals(1, List.of(), List.of(MEGATRON)));
        Position elsewhere = new Position(100, 64, 100, Position.OVERWORLD);
        unknown.reported(elsewhere);

        assertEquals(UnknownShopkeepers.Verdict.HAS_AI, unknown.judge(null, false, MEGATRON, known));
        assertEquals(UnknownShopkeepers.Verdict.HAS_AI, unknown.judge("Bob", false, MEGATRON, known));
        assertEquals(UnknownShopkeepers.Verdict.OPTIMISED_VILLAGER, unknown.judge("Lobotomite", true, MEGATRON, known));
        assertEquals(UnknownShopkeepers.Verdict.KNOWN, unknown.judge("Megatron", true, MEGATRON, known));
        assertEquals(UnknownShopkeepers.Verdict.REPORTED, unknown.judge("Columner", true, elsewhere, known));
        assertEquals(
                UnknownShopkeepers.Verdict.UNKNOWN,
                unknown.judge("Columner", true, new Position(500, 64, 100, Position.OVERWORLD), known));
    }

    @Test
    void leavesOutAShopReportedInThisGame() {
        UnknownShopkeepers unknown = new UnknownShopkeepers();
        Position elsewhere = new Position(100, 64, 100, Position.OVERWORLD);

        unknown.reported(MEGATRON);

        assertFalse(
                unknown.isUnknown("Megatron", true, new Position(-355, 100, 54, Position.OVERWORLD), KnownShops.NONE));
        assertTrue(unknown.isUnknown("Columner", true, elsewhere, KnownShops.NONE));
    }
}
