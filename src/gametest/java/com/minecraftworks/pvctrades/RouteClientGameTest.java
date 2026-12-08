package com.minecraftworks.pvctrades;

import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * Boots the game, gives the mod a synced cart as the sync server would, and
 * checks that the route shows and that reaching a stop ticks it off. Never
 * talks to the real sync server: the mod is not connected, the messages are
 * handed to it directly.
 */
@SuppressWarnings("UnstableApiUsage")
public final class RouteClientGameTest implements FabricClientGameTest {
    private static final String NEAR = "near";
    private static final String FAR = "far";

    @Override
    public void runTest(ClientGameTestContext context) {
        PvcTradesClient.Running mod = PvcTradesClient.running;
        if (mod == null) {
            throw new AssertionError("The PVC Trades mod did not initialise");
        }
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getClientWorld().waitForChunksRender();
            Position start = context.computeOnClient(client -> PvcTradesClient.position(player(client)));
            Position near = new Position(
                    Math.floor(start.x()) + 20, Math.floor(start.y()), Math.floor(start.z()), Position.OVERWORLD);
            Position far = new Position(
                    Math.floor(start.x()) - 300,
                    Math.floor(start.y()),
                    Math.floor(start.z()) + 120,
                    Position.OVERWORLD);

            context.runOnClient(client -> {
                // A port nothing listens on: even a reconnect could never reach the real server
                mod.config().syncUrl = "http://127.0.0.1:9/";
                // Single-player test mode, as the player turns it on (not paired yet: no connection)
                player(client).connection.sendCommand("pvctrades singleplayer");
            });
            if (!context.computeOnClient(client -> mod.config().singleplayer)) {
                throw new AssertionError("/pvctrades singleplayer did not turn the test mode on");
            }
            context.runOnClient(client -> {
                mod.config().token = "AAAAAAAAAAAAAAAAAAAAAA.BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB";
                mod.controller().message(welcome(near, far));
            });
            context.waitTicks(5);
            assertRoute(context, mod, List.of(NEAR, FAR));
            context.takeScreenshot("pvctrades-route");

            singleplayer
                    .getServer()
                    .runCommand(String.format(Locale.ROOT, "tp @a %.1f %.1f %.1f", near.x() + 2, near.y(), near.z()));
            context.waitFor(client -> mod.controller().route().size() == 1);
            assertRoute(context, mod, List.of(FAR));
            context.takeScreenshot("pvctrades-route-after-arrival");

            // Test mode off: nothing shows in a single-player world
            context.runOnClient(client -> player(client).connection.sendCommand("pvctrades singleplayer"));
            context.waitTicks(2);
            assertRoute(context, mod, List.of());

            context.runOnClient(client -> mod.config().unpair());
        }
    }

    private static LocalPlayer player(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            throw new AssertionError("No player in the world");
        }
        return player;
    }

    private static void assertRoute(ClientGameTestContext context, PvcTradesClient.Running mod, List<String> expected) {
        List<String> keys = context.computeOnClient(
                client -> mod.controller().route().stream().map(Stop::key).toList());
        if (!keys.equals(expected)) {
            throw new AssertionError("Route " + keys + ", expected " + expected);
        }
    }

    /** The server's welcome with a cart of two trades and the route through them (docs/sync-protocol.md). */
    private static String welcome(Position near, Position far) {
        JsonArray entries = new JsonArray();
        entries.add(entry("cart", NEAR, cart(near, "Elytra", "Ann")));
        entries.add(entry("cart", FAR, cart(far, "Blaze Rod", "Bob")));
        JsonObject plan = new JsonObject();
        JsonArray order = new JsonArray();
        order.add(NEAR);
        order.add(FAR);
        plan.add("order", order);
        plan.addProperty("at", 1);
        entries.add(entry("route", "plan", plan));

        JsonObject welcome = new JsonObject();
        welcome.addProperty("type", "welcome");
        welcome.addProperty("deviceId", "gametest");
        welcome.addProperty("rev", 1);
        welcome.addProperty("full", true);
        welcome.add("applied", new JsonArray());
        welcome.addProperty("watchers", 0);
        welcome.add("entries", entries);
        return welcome.toString();
    }

    private static JsonObject entry(String collection, String key, JsonObject value) {
        JsonObject entry = new JsonObject();
        entry.addProperty("c", collection);
        entry.addProperty("k", key);
        entry.add("v", value);
        return entry;
    }

    private static JsonObject cart(Position place, String result, String owner) {
        JsonObject cost = new JsonObject();
        cost.addProperty("name", "Diamond");
        cost.addProperty("amount", 3);
        JsonArray costs = new JsonArray();
        costs.add(cost);
        JsonObject trade = new JsonObject();
        trade.addProperty("x", (int) place.x());
        trade.addProperty("y", (int) place.y());
        trade.addProperty("z", (int) place.z());
        trade.addProperty("world", place.world());
        trade.addProperty("result", result);
        trade.addProperty("resultAmount", 1);
        trade.add("costs", costs);
        trade.addProperty("owner", owner);
        JsonObject cart = new JsonObject();
        cart.addProperty("q", 2);
        cart.add("t", trade);
        return cart;
    }
}
