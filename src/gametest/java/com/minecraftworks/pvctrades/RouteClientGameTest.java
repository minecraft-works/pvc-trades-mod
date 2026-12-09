package com.minecraftworks.pvctrades;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.marker.PanelPosition;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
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
            // A Nether stop whose overworld side is far beyond the view's far plane, where a projection
            // mirrors the point: the marker shows its overworld place and names the Nether
            Position far = new Position(
                    Math.floor((start.x() - 4000) / 8),
                    Math.floor(start.y()),
                    Math.floor((start.z() + 1600) / 8),
                    Position.NETHER);
            Position farHere = Objects.requireNonNull(far.in(Position.OVERWORLD));

            context.runOnClient(client -> {
                // Ports nothing listens on: the real servers are never reached
                mod.config().syncUrl = "http://127.0.0.1:9/";
                mod.config().historyUrl = "http://127.0.0.1:9/";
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
            // Facing east, towards the first stop: its marker is in view
            singleplayer
                    .getServer()
                    .runCommand(
                            String.format(Locale.ROOT, "tp @a %.1f %.1f %.1f -90 0", start.x(), start.y(), start.z()));
            context.waitTicks(5);
            assertRoute(context, mod, List.of(NEAR, FAR));
            context.takeScreenshot("pvctrades-route");

            singleplayer
                    .getServer()
                    .runCommand(String.format(Locale.ROOT, "tp @a %.1f %.1f %.1f", near.x() + 2, near.y(), near.z()));
            context.waitFor(client -> mod.controller().route().size() == 1);
            assertRoute(context, mod, List.of(FAR));
            context.takeScreenshot("pvctrades-route-after-arrival");

            // Facing the stop 4.3 km away: its marker is in the middle of the screen, not mirrored
            Position arrived = context.computeOnClient(client -> PvcTradesClient.position(player(client)));
            float yaw = (float)
                    Math.toDegrees(Math.atan2(-(farHere.x() + 0.5 - arrived.x()), farHere.z() + 0.5 - arrived.z()));
            singleplayer
                    .getServer()
                    .runCommand(String.format(
                            Locale.ROOT, "tp @a %.1f %.1f %.1f %.1f 0", arrived.x(), arrived.y(), arrived.z(), yaw));
            context.waitTicks(3);
            ScreenPlacement farMarker = context.computeOnClient(client -> WorldMarkerHud.place(
                    client, 400, 200, new Vec3(farHere.x() + 0.5, farHere.y() + 1.2, farHere.z() + 0.5)));
            if (!farMarker.onScreen() || Math.abs(farMarker.x() - 200) > 20) {
                throw new AssertionError("The far stop's marker is not ahead: " + farMarker);
            }
            context.takeScreenshot("pvctrades-route-far-ahead");
            singleplayer
                    .getServer()
                    .runCommand(String.format(
                            Locale.ROOT, "tp @a %.1f %.1f %.1f -90 0", arrived.x(), arrived.y(), arrived.z()));
            context.waitTicks(3);

            // A shop 6 blocks ahead: its deals show next to it
            Position here = context.computeOnClient(client -> PvcTradesClient.position(player(client)));
            Position shop = new Position(
                    Math.floor(here.x()) + 6, Math.floor(here.y()), Math.floor(here.z()), Position.OVERWORLD);
            context.runOnClient(client -> mod.deals().accept(ShopDeals.parse(shopDeals(shop))));
            context.waitFor(client -> !mod.deals().visible().isEmpty());
            context.takeScreenshot("pvctrades-deals");

            // The settings screen opens by command, and its settings apply at once
            context.runOnClient(client -> player(client).connection.sendCommand("pvctrades settings"));
            context.waitForScreen(SettingsScreen.class);
            context.takeScreenshot("pvctrades-settings");
            context.runOnClient(client -> {
                client.setScreen(null);
                mod.config().setPanel(new PanelPosition(PanelPosition.MAX, PanelPosition.MAX));
                mod.config().dealsFixed = true;
                mod.config().dealsX = 0;
                mod.config().dealsY = 0;
                mod.config().panelScale = 150;
                mod.config().markerScale = 150;
            });
            context.waitTicks(2);
            context.takeScreenshot("pvctrades-settings-applied");
            context.runOnClient(client -> {
                mod.config().setPanel(PanelPosition.DEFAULT);
                mod.config().dealsFixed = false;
                mod.config().panelScale = 100;
                mod.config().markerScale = 100;
            });
            // Test mode off: nothing shows in a single-player world
            context.runOnClient(client -> player(client).connection.sendCommand("pvctrades singleplayer"));
            context.waitTicks(2);
            assertRoute(context, mod, List.of());

            context.runOnClient(client -> {
                mod.config().unpair();
                mod.config().save();
            });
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

    /** A shop deals document (docs/shop-deals.md in the web app) with one shop of three offers. */
    private static String shopDeals(Position place) {
        JsonArray offers = new JsonArray();
        offers.add(offer("Elytra", 1, "Diamond block", 12, -18, true));
        offers.add(offer("Mending book", 1, "Emerald", 40, 35, false));
        offers.add(offer("Phantom membrane", 16, "Diamond", 1, null, null));
        JsonArray shops = new JsonArray();
        shops.add(shop(place, "Ann", offers));
        JsonObject document = new JsonObject();
        document.addProperty("v", 1);
        document.addProperty("at", 1);
        document.add("shops", shops);
        return document.toString();
    }

    private static JsonObject shop(Position place, String owner, JsonArray offers) {
        JsonObject shop = new JsonObject();
        shop.addProperty("x", (int) place.x());
        shop.addProperty("y", (int) place.y());
        shop.addProperty("z", (int) place.z());
        shop.addProperty("world", place.world());
        shop.addProperty("owner", owner);
        shop.add("offers", offers);
        return shop;
    }

    private static JsonObject offer(
            String item, int amount, String cost, int price, @Nullable Integer deal, @Nullable Boolean good) {
        JsonObject costItem = new JsonObject();
        costItem.addProperty("name", cost);
        costItem.addProperty("amount", price);
        JsonArray costs = new JsonArray();
        costs.add(costItem);
        JsonObject offer = new JsonObject();
        offer.addProperty("item", item);
        offer.addProperty("amount", amount);
        offer.add("costs", costs);
        offer.addProperty("stock", 5);
        if (deal != null) {
            offer.addProperty("deal", deal);
        }
        if (good != null) {
            offer.addProperty("good", good);
        }
        return offer;
    }

    /** The server's welcome with a cart of two trades and the route through them (docs/sync-protocol.md). */
    private static String welcome(Position near, Position far) {
        JsonArray entries = new JsonArray();
        entries.add(entry("cart", NEAR, cart(near, "Elytra", "Ann", "Diamond", 3)));
        entries.add(
                entry("cart", FAR, cart(far, "Blaze Rod", "Bob the Very Long Shop Owner Name", "Emerald block", 864)));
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

    private static JsonObject cart(Position place, String result, String owner, String costName, int costAmount) {
        JsonObject cost = new JsonObject();
        cost.addProperty("name", costName);
        cost.addProperty("amount", costAmount);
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
