package com.minecraftworks.pvctrades.deals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

class ShopDealsTest {
    /** docs/shop-deals/example.json of the web app, copied to the test resources. */
    static String example() {
        try (InputStream in =
                Objects.requireNonNull(ShopDealsTest.class.getResourceAsStream("/shop-deals/example.json"))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void readsTheWebAppsExample() {
        ShopDeals deals = ShopDeals.parse(example());

        assertEquals(1796749200, deals.at());
        assertEquals(2, deals.shops().size());
        ShopDeals.Shop wings = deals.shops().getFirst();
        assertEquals(new Position(100, 64, 200, Position.OVERWORLD), wings.place());
        assertEquals("Ann", wings.seller());
        ShopDeals.Offer elytra = wings.offers().getFirst();
        assertEquals(
                new ShopDeals.Offer(
                        "Elytra", 1, List.of(new Stop.Cost("Diamond block", 12)), 4, -18, true, false, "ELYTRA", null),
                elytra);
        assertTrue(wings.offers().get(1).estimate());
        assertEquals(2, wings.offers().get(2).costs().size());
        ShopDeals.Offer map = wings.offers().get(3);
        assertEquals("FILLED_MAP", map.type());
        assertEquals("Sunset", map.name());
        ShopDeals.Offer admin = deals.shops().get(1).offers().getFirst();
        assertNull(admin.stock());
        assertNull(admin.good());
        assertEquals(Position.NETHER, deals.shops().get(1).place().world());
        assertEquals(List.of(new Position(104, 64, 200, Position.OVERWORLD)), deals.closed());
    }

    @Test
    void readsTheClosedShopsSkippingInvalidPlacesAndTakesNoneFromOlderDocuments() {
        ShopDeals deals = ShopDeals.parse("""
                {"v":1,"at":5,"shops":[],"closed":[
                  {"x":1,"y":2,"z":3,"world":"the_nether"},{"x":"nowhere"},7]}
                """);

        assertEquals(List.of(new Position(1, 2, 3, Position.NETHER)), deals.closed());
        assertEquals(
                List.of(), ShopDeals.parse("{\"v\":1,\"at\":5,\"shops\":[]}").closed());
    }

    @Test
    void skipsWhatItCannotReadAndIgnoresUnknownFields() {
        ShopDeals deals = ShopDeals.parse("""
                {"v":1,"at":5,"new":true,"shops":[
                  {"x":1,"y":2,"z":3,"world":"overworld","offers":[
                    {"item":"Bread","amount":3,"costs":[{"name":"Emerald","amount":1}],"colour":"red"},
                    {"item":"Broken"}]},
                  {"x":"nowhere","offers":[]},
                  {"x":4,"y":5,"z":6,"world":"overworld","offers":[]}]}
                """);

        assertEquals(1, deals.shops().size());
        assertEquals(1, deals.shops().getFirst().offers().size());
        assertFalse(deals.shops().getFirst().offers().getFirst().estimate());
        assertNull(deals.shops().getFirst().offers().getFirst().type());
    }

    @Test
    void refusesAnotherVersionOrNoJson() {
        assertThrows(IllegalArgumentException.class, () -> ShopDeals.parse("{\"v\":2,\"shops\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> ShopDeals.parse("<html>"));
        assertEquals(
                0, ShopDeals.parse("{\"v\":1,\"at\":0,\"shops\":[]}").shops().size());
    }
}
