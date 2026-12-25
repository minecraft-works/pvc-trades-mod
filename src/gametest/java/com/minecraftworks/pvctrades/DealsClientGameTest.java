package com.minecraftworks.pvctrades;

import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import com.minecraftworks.pvctrades.client.screen.SettingsScreen;
import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.marker.PanelPosition;
import com.minecraftworks.pvctrades.report.FoundShops;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The shop deals next to a shop ahead, and the settings: the screen opens by command and its settings apply at
 * once.
 */
@SuppressWarnings("UnstableApiUsage")
public final class DealsClientGameTest implements FabricClientGameTest {
    /** Ticks a found shop whose shopkeeper is gone takes to be forgotten: 30 looks every 10 ticks, and some slack. */
    private static final int GONE_TICKS = 400;

    @Override
    public void runTest(ClientGameTestContext context) {
        GameTestWorld.run(context, "deals", DealsClientGameTest::deals);
    }

    private static void deals(GameTestWorld world) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        world.clearChat();
        // A shop 6 blocks ahead: its deals show next to it
        Position here = world.position();
        Position shop =
                new Position(Math.floor(here.x()) + 6, Math.floor(here.y()), Math.floor(here.z()), Position.OVERWORLD);
        world.acceptDeals(shop);
        context.waitFor(client -> !mod.deals().visible().isEmpty());
        context.takeScreenshot("pvctrades-deals");
        // Looking at it: the shop's place as the shop deals give it, which the presence tells the web pages
        context.waitFor(client -> shop.equals(mod.deals().looked()));
        context.runOnClient(client -> mod.controller().message(GameTestDocuments.watchers(1)));
        context.waitFor(client -> {
            String sent = mod.controller().lastPresence();
            return sent != null && sent.contains("\"look\":{\"x\":" + (int) shop.x() + ",");
        });
        unknownShops(world, shop);
        groupedShops(world);

        // The settings screen opens by command, and its settings apply at once
        world.command("pvctrades settings");
        context.waitForScreen(SettingsScreen.class);
        context.takeScreenshot("pvctrades-settings");
        try {
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                mod.config().setPanel(new PanelPosition(PanelPosition.MAX, PanelPosition.MAX));
                mod.config().dealsFixed = true;
                mod.config().dealsX = 0;
                mod.config().dealsY = 0;
                mod.config().panelScale = 150;
                mod.config().markerScale = 150;
            });
            context.waitTicks(2);
            context.takeScreenshot("pvctrades-settings-applied");
        } finally {
            // The next tests' screenshots show the usual layout
            context.runOnClient(client -> {
                mod.config().setPanel(PanelPosition.DEFAULT);
                mod.config().dealsFixed = false;
                mod.config().panelScale = 100;
                mod.config().markerScale = 100;
            });
        }
    }

    /**
     * A shopkeeper without AI that the shop deals don't list gets the hint, also walled in (marked through walls, as the route marker) and also
     * without a name tag; a villager named Lobotomite (the server's optimisation) doesn't, {@code /pvctrades
     * shopkeepers} says why, and closed shops at their places make them known.
     */
    private static void unknownShops(GameTestWorld world, Position listed) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        Position unknown = new Position(listed.x() - 1, listed.y(), listed.z() + 3, Position.OVERWORLD);
        Position spider = new Position(listed.x() + 3, listed.y(), listed.z() - 3, Position.OVERWORLD);
        world.server(String.format(
                Locale.ROOT,
                "fill %d %d %d %d %d %d minecraft:stone hollow",
                (int) unknown.x() - 1,
                (int) unknown.y(),
                (int) unknown.z() - 1,
                (int) unknown.x() + 1,
                (int) unknown.y() + 2,
                (int) unknown.z() + 1));
        world.server(summon("villager", unknown, "Megatron"));
        world.server(summon(
                "villager",
                new Position(listed.x() - 1, listed.y(), listed.z() - 3, Position.OVERWORLD),
                "Lobotomite"));
        world.server(summon("spider", spider, null));
        context.waitFor(client -> mod.hints().hints().size() >= 2);
        context.waitTicks(20);
        int hinted = context.computeOnClient(client -> mod.hints().hints().size());
        if (hinted != 2) {
            throw new AssertionError(hinted + " shopkeepers pointed out, expected Megatron and the spider");
        }
        String described = context.computeOnClient(
                client -> String.join("\n", mod.hints().describe(GameTestWorld.player(client))));
        if (!described.contains("Megatron (Villager, ")
                || !described.contains("No name tag (Spider, ")
                || !described.contains("m): not on the website: marked")
                || !described.contains("Lobotomite (Villager, ")
                || !described.contains("m): an optimised villager")) {
            throw new AssertionError("/pvctrades shopkeepers said:\n" + described);
        }
        // Pointed out, each is a found shop at once: spotted, striped, kept whatever the website lists later
        context.waitFor(client -> {
            FoundShops.Shop spotted = mod.found().at(unknown);
            return spotted != null && spotted.kind() == FoundShops.Kind.SPOTTED;
        });
        context.takeScreenshot("pvctrades-unknown-shop");
        try {
            foundShop(world, spider);
            context.runOnClient(client -> {
                ShopDeals deals = mod.deals().deals();
                mod.deals().accept(new ShopDeals(deals.at(), deals.shops(), List.of(unknown, spider)));
            });
            context.waitFor(client -> mod.hints().hints().isEmpty());
            context.waitTicks(20);
            if (context.computeOnClient(client -> mod.found().at(unknown)) == null) {
                throw new AssertionError("A found shop was forgotten once the website listed it");
            }
            // The admin removes the spider: its shop is forgotten once it's missing a while, Megatron's stays
            world.server("kill @e[type=minecraft:spider]");
            context.waitFor(client -> mod.found().at(spider) == null, GONE_TICKS);
            if (context.computeOnClient(client -> mod.found().at(unknown)) == null) {
                throw new AssertionError("A found shop whose shopkeeper is still there was forgotten");
            }
        } finally {
            // The next tests start without found shops
            context.runOnClient(client -> mod.found().clear());
        }
    }

    /**
     * Used, the unnamed spider answers that it has no offers: its found shop turns grey, marked with its distance, at the
     * screen's edge once out of view.
     */
    private static void foundShop(GameTestWorld world, Position spider) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        {
            context.runOnClient(client -> {
                LocalPlayer player = GameTestWorld.player(client);
                Mob mob = player.level()
                        .getEntitiesOfClass(
                                Mob.class,
                                player.getBoundingBox().inflate(32),
                                entity -> entity.getCustomName() == null && entity.isNoAi())
                        .getFirst();
                mod.found().used(mob);
                mod.found().message(Component.literal("This shop currently has no offers. Check again later!"));
            });
            FoundShops.Shop found =
                    context.computeOnClient(client -> mod.found().at(spider));
            if (found == null || found.kind() != FoundShops.Kind.NO_OFFERS) {
                throw new AssertionError("The spider is no found shop without offers: " + found);
            }
            context.waitTicks(2);
            context.takeScreenshot("pvctrades-found-shop");
            Position start = world.start();
            world.teleport(start.x() - 30, start.y(), start.z(), 90, 0);
            context.waitTicks(5);
            context.takeScreenshot("pvctrades-found-shop-edge");
            world.teleport(start.x(), start.y(), start.z(), -90, 0);
            context.waitTicks(5);
        }
    }

    /**
     * Four shopkeepers side by side 20 blocks ahead: their admin shops show as squares only, those that would overlap as
     * one; only the one aimed at gets its distance, with "+N" for the others it stands for.
     */
    private static void groupedShops(GameTestWorld world) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        Position start = world.start();
        try {
            for (int i = 0; i < 4; i++) {
                world.server(summon(
                        "villager",
                        new Position(
                                Math.floor(start.x()) + 20,
                                Math.floor(start.y()),
                                Math.floor(start.z()) - 8 + i,
                                Position.OVERWORLD),
                        "Stall " + i));
            }
            try {
                context.waitFor(client -> mod.found().nearest().size() >= 4);
            } catch (AssertionError e) {
                String said = context.computeOnClient(
                        client -> String.join("\n", mod.hints().describe(GameTestWorld.player(client))));
                throw new AssertionError(
                        "Found "
                                + context.computeOnClient(
                                        client -> mod.found().nearest().size())
                                + " shops; /pvctrades shopkeepers said:\n" + said,
                        e);
            }
            context.waitTicks(2);
            context.takeScreenshot("pvctrades-found-shops-grouped");
        } finally {
            context.runOnClient(client -> mod.found().clear());
        }
    }

    /** A mob without AI that stays, with a name tag unless {@code null}. */
    private static String summon(String type, Position place, @Nullable String name) {
        return String.format(
                Locale.ROOT,
                "summon %s %.1f %.1f %.1f {NoAI:1b,PersistenceRequired:1b%s}",
                type,
                place.x() + 0.5,
                place.y(),
                place.z() + 0.5,
                name == null ? "" : ",CustomName:\"" + name + "\"");
    }
}
