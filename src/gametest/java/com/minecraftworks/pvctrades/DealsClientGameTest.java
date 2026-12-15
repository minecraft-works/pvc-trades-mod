package com.minecraftworks.pvctrades;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import com.minecraftworks.pvctrades.client.screen.SettingsScreen;
import com.minecraftworks.pvctrades.marker.PanelPosition;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The shop deals next to a shop ahead, and the settings: the screen opens by command and its settings apply at
 * once.
 */
@SuppressWarnings("UnstableApiUsage")
public final class DealsClientGameTest implements FabricClientGameTest {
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
}
