package com.minecraftworks.pvctrades;

import java.util.List;
import java.util.Objects;

import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import com.minecraftworks.pvctrades.client.hud.WorldMarkerHud;
import com.minecraftworks.pvctrades.marker.ScreenPlacement;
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

        // Test mode off: nothing shows in a single-player world
        world.command("pvctrades singleplayer");
        context.waitTicks(2);
        world.assertRoute(List.of());
    }
}
