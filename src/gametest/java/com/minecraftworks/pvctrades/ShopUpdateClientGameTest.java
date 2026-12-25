package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.phys.EntityHitResult;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.report.FoundShops;
import com.minecraftworks.pvctrades.report.ShopReport;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * A server shop the website lists with other trades than its trade window shows gets "Update on PVC Trades" once its
 * trades are in; one the website lists with the window's own trades gets none.
 */
@SuppressWarnings("UnstableApiUsage")
public final class ShopUpdateClientGameTest implements FabricClientGameTest {
    private static final String UPDATE = "Update on PVC Trades";

    @Override
    public void runTest(ClientGameTestContext context) {
        GameTestWorld.run(context, "shop update", ShopUpdateClientGameTest::update);
    }

    private static void update(GameTestWorld world) {
        ClientGameTestContext context = world.context();
        Position start = world.start();
        Position place = new Position(
                Math.floor(start.x()) + 2, Math.floor(start.y()), Math.floor(start.z()), Position.OVERWORLD);
        // A wandering trader always has trades: the website's list is made from them, or from made-up ones
        world.server(String.format(
                Locale.ROOT,
                "summon wandering_trader %.1f %.1f %.1f {NoAI:1b,PersistenceRequired:1b,CustomName:\"Totems\"}",
                place.x() + 0.5,
                place.y(),
                place.z() + 0.5));
        context.waitFor(client -> villager(client) != null);

        list(
                world,
                place,
                List.of(new ShopDeals.Offer(
                        "Totem of undying",
                        1,
                        List.of(new Stop.Cost("Diamond", 3)),
                        null,
                        null,
                        null,
                        false,
                        "TOTEM_OF_UNDYING",
                        null)));
        open(world);
        context.waitFor(ShopUpdateClientGameTest::updateShown);
        context.takeScreenshot("pvctrades-shop-update");
        List<ShopDeals.Offer> shown = context.computeOnClient(ShopUpdateClientGameTest::windowOffers);
        close(world);

        list(world, place, shown);
        open(world);
        context.waitFor(client -> client.gui.screen() instanceof MerchantScreen merchant
                && !merchant.getMenu().getOffers().isEmpty());
        context.waitTicks(5);
        if (context.computeOnClient(ShopUpdateClientGameTest::updateShown)) {
            throw new AssertionError("Update offered for a shop whose trades the website already shows");
        }
        close(world);

        // A server shop the website lists is a found shop too, with trades: black, with its distance
        PvcTradesClient.Running mod = world.mod();
        try {
            context.waitFor(client -> {
                FoundShops.Shop found = mod.found().at(place);
                return found != null && found.kind() == FoundShops.Kind.TRADES;
            });
        } finally {
            context.runOnClient(client -> mod.found().clear());
        }
    }

    /** The shop deals with the server's shop "Totems" at a place, with these offers. */
    private static void list(GameTestWorld world, Position place, List<ShopDeals.Offer> offers) {
        ShopDeals.Shop shop = new ShopDeals.Shop(place, "Totems", "Server Admins", offers);
        world.context().runOnClient(client -> world.mod().deals().accept(new ShopDeals(1, List.of(shop))));
    }

    /** The open trade window's trades as the shop deals write them. */
    private static List<ShopDeals.Offer> windowOffers(Minecraft client) {
        if (!(client.gui.screen() instanceof MerchantScreen merchant)) {
            throw new AssertionError("No trade window");
        }
        List<ShopDeals.Offer> offers = new ArrayList<>();
        for (MerchantOffer offer : merchant.getMenu().getOffers()) {
            List<Stop.Cost> costs = new ArrayList<>();
            for (ItemStack cost : List.of(offer.getCostA(), offer.getCostB())) {
                if (!cost.isEmpty()) {
                    costs.add(new Stop.Cost("Cost", cost.getCount()));
                }
            }
            ItemStack result = offer.getResult();
            String type = ShopReport.itemType(result.typeHolder().getRegisteredName());
            offers.add(new ShopDeals.Offer(type, result.getCount(), costs, null, null, null, false, type, null));
        }
        return offers;
    }

    private static void open(GameTestWorld world) {
        world.context().runOnClient(client -> {
            LocalPlayer player = GameTestWorld.player(client);
            Mob villager = villager(client);
            if (villager == null || client.gameMode == null) {
                throw new AssertionError("No shopkeeper to open");
            }
            EntityHitResult hit = new EntityHitResult(villager);
            // As a right-click does: the mod learns which shopkeeper the window is of
            UseEntityCallback.EVENT
                    .invoker()
                    .interact(player, player.level(), InteractionHand.MAIN_HAND, villager, hit);
            client.gameMode.interact(player, villager, hit, InteractionHand.MAIN_HAND);
        });
        world.context().waitForScreen(MerchantScreen.class);
    }

    private static void close(GameTestWorld world) {
        world.context().runOnClient(client -> GameTestWorld.player(client).closeContainer());
        world.context().waitFor(client -> client.gui.screen() == null);
    }

    private static boolean updateShown(Minecraft client) {
        if (!(client.gui.screen() instanceof MerchantScreen screen)) {
            return false;
        }
        return Screens.getWidgets(screen).stream()
                .anyMatch(widget ->
                        widget.visible && UPDATE.equals(widget.getMessage().getString()));
    }

    private static @Nullable Mob villager(Minecraft client) {
        LocalPlayer player = GameTestWorld.player(client);
        return player
                .level()
                .getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(8), Mob::isNoAi)
                .stream()
                .findFirst()
                .orElse(null);
    }
}
