package com.minecraftworks.pvctrades;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import com.minecraftworks.pvctrades.client.hud.DebugText;
import com.minecraftworks.pvctrades.client.hud.WorldMarkerHud;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
import com.minecraftworks.pvctrades.route.ArrivalTimer;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The route: a synced cart shows as the panel and the next stop's marker, reaching a stop ticks it off, a stop far
 * away or behind is marked where it is, and nothing shows once the test mode is off. Never talks to the real sync
 * server: the mod is not connected, the messages are handed to it directly ({@link GameTestWorld}).
 */
@SuppressWarnings("UnstableApiUsage")
public final class RouteClientGameTest implements FabricClientGameTest {
    /** Long enough for the 5 seconds at a stop, however fast the test ticks. */
    private static final int ARRIVAL_TICKS = 20 * 60;
    /** Long enough for a presence: at most four a second. */
    private static final int PRESENCE_TICKS = 20 * 10;

    @Override
    public void runTest(ClientGameTestContext context) {
        GameTestWorld.run(context, "route", RouteClientGameTest::route);
    }

    private static void route(GameTestWorld world) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        Position near = world.near();
        Position farHere = Objects.requireNonNull(world.far().in(Position.OVERWORLD));
        world.assertRoute(List.of(GameTestWorld.NEAR, GameTestWorld.FAR));
        context.takeScreenshot("pvctrades-route");
        hitboxesKeepTheRoute(context);

        untickedAtTheStop(world);
        world.teleport(near.x() + 2, near.y(), near.z(), -90, 0);
        // Reached after 5 seconds there (the client's clock), not at once
        context.waitTicks(5);
        world.assertRoute(List.of(GameTestWorld.NEAR, GameTestWorld.FAR));
        context.waitFor(client -> mod.controller().route().size() == 1, ARRIVAL_TICKS);
        world.assertRoute(List.of(GameTestWorld.FAR));
        context.takeScreenshot("pvctrades-route-after-arrival");

        // Facing the stop 4.3 km away: its marker is in the middle of the screen, not mirrored
        Position arrived = world.position();
        float yaw =
                (float) Math.toDegrees(Math.atan2(-(farHere.x() + 0.5 - arrived.x()), farHere.z() + 0.5 - arrived.z()));
        world.teleport(arrived.x(), arrived.y(), arrived.z(), yaw, 0);
        context.waitTicks(3);
        ScreenPlacement farMarker = context.computeOnClient(client -> WorldMarkerHud.place(
                client, 400, 200, new Vec3(farHere.x() + 0.5, farHere.y() + 1.2, farHere.z() + 0.5)));
        if (!farMarker.onScreen() || Math.abs(farMarker.x() - 200) > 20) {
            throw new AssertionError("The far stop's marker is not ahead: " + farMarker);
        }
        context.takeScreenshot("pvctrades-route-far-ahead");
        // Turned right until the stop is 127° to the left, behind: an arrow on the left edge, never a
        // square on the right (26.x's reversed depth projects a point behind as if in view, mirrored)
        for (int turn : new int[] {127, -127}) {
            world.teleport(arrived.x(), arrived.y(), arrived.z(), yaw + turn, 0);
            context.waitTicks(3);
            ScreenPlacement behind = context.computeOnClient(client -> WorldMarkerHud.place(
                    client, 400, 200, new Vec3(farHere.x() + 0.5, farHere.y() + 1.2, farHere.z() + 0.5)));
            boolean left = turn > 0;
            if (behind.onScreen() || (left ? behind.x() > 100 : behind.x() < 300)) {
                throw new AssertionError(
                        "The stop behind is not at the " + (left ? "left" : "right") + " edge: " + behind);
            }
            if (left) {
                context.takeScreenshot("pvctrades-route-behind-left");
            }
        }

        presence(world, arrived);

        // Test mode off: nothing shows in a single-player world, and the pages hear the player left
        world.command("pvctrades singleplayer");
        context.waitTicks(2);
        world.assertRoute(List.of());
        String gone = context.computeOnClient(client -> mod.controller().lastPresence());
        if (gone == null || !gone.contains("\"gone\":true")) {
            throw new AssertionError("No gone presence on leaving: " + gone);
        }
    }

    /**
     * A debug option always on (the hitboxes, F3+B) draws no text: the route shows on, and only the debug screen's
     * text (F3) hides it. 26.x's {@code showDebugScreen()} counts such an option, and the route stayed hidden for good.
     */
    private static void hitboxesKeepTheRoute(ClientGameTestContext context) {
        context.runOnClient(client ->
                client.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.ALWAYS_ON));
        try {
            context.waitTicks(2);
            if (context.computeOnClient(DebugText::shown)) {
                throw new AssertionError("The hitboxes count as the debug screen: the route would hide");
            }
            context.takeScreenshot("pvctrades-route-hitboxes");
            context.runOnClient(client -> client.debugEntries.setOverlayVisible(true));
            context.waitTicks(2);
            if (!context.computeOnClient(DebugText::shown)) {
                throw new AssertionError("The debug screen's text doesn't count: the route would cover it");
            }
        } finally {
            context.runOnClient(client -> {
                client.debugEntries.setOverlayVisible(false);
                client.debugEntries.setStatus(DebugScreenEntries.ENTITY_HITBOXES, DebugScreenEntryStatus.NEVER);
            });
        }
    }

    /**
     * A stop unticked on the website while the player stands at it is not reached again by standing on (ADR-050 in
     * the web repo): only after the player has been away. Leaves the player away from the near stop.
     */
    private static void untickedAtTheStop(GameTestWorld world) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        Position near = world.near();
        context.runOnClient(
                client -> mod.controller().message(GameTestDocuments.progress(2, GameTestWorld.NEAR, true)));
        context.waitTicks(2);
        world.assertRoute(List.of(GameTestWorld.FAR));
        world.teleport(near.x() + 2, near.y(), near.z(), -90, 0);
        context.waitFor(client -> Math.abs(GameTestWorld.player(client).getX() - (near.x() + 2)) < 0.5);
        context.waitTicks(2);
        context.runOnClient(
                client -> mod.controller().message(GameTestDocuments.progress(3, GameTestWorld.NEAR, false)));
        context.waitTicks(2);
        world.assertRoute(List.of(GameTestWorld.NEAR, GameTestWorld.FAR));
        long until = System.currentTimeMillis() + ArrivalTimer.DWELL_MS + 1_000;
        context.waitFor(client -> System.currentTimeMillis() >= until, ARRIVAL_TICKS);
        world.assertRoute(List.of(GameTestWorld.NEAR, GameTestWorld.FAR));
        long left = context.computeOnClient(client -> mod.controller()
                .arrivalLeft(mod.controller().route().stream()
                        .filter(stop -> stop.key().equals(GameTestWorld.NEAR))
                        .findFirst()
                        .orElseThrow()));
        if (left != -1) {
            throw new AssertionError("The unticked stop counts down again while the player stays: " + left);
        }
        world.teleport(near.x() + 12, near.y(), near.z(), -90, 0);
        context.waitFor(client -> Math.abs(GameTestWorld.player(client).getX() - (near.x() + 12)) < 0.5);
        context.waitTicks(2);
    }

    /** A page watches: the presence says how the player moves, walking and then in a boat. */
    private static void presence(GameTestWorld world, Position at) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        context.runOnClient(client -> mod.controller().message(GameTestDocuments.watchers(1)));
        waitForPresence(world, "\"travel\":\"walk\"");
        world.server(String.format(Locale.ROOT, "summon minecraft:oak_boat %.1f %.1f %.1f", at.x(), at.y(), at.z()));
        world.server("ride @p mount @e[type=minecraft:oak_boat,limit=1,sort=nearest]");
        try {
            waitForPresence(world, "\"travel\":\"boat\"");
        } finally {
            world.server("ride @p dismount");
            world.server("kill @e[type=minecraft:oak_boat]");
        }
    }

    private static void waitForPresence(GameTestWorld world, String part) {
        PvcTradesClient.Running mod = world.mod();
        try {
            world.context()
                    .waitFor(
                            client -> {
                                String sent = mod.controller().lastPresence();
                                return sent != null && sent.contains(part);
                            },
                            PRESENCE_TICKS);
        } catch (AssertionError | RuntimeException e) {
            String last =
                    world.context().computeOnClient(client -> mod.controller().lastPresence());
            throw new AssertionError("No presence with " + part + "; the last: " + last, e);
        }
    }
}
