package com.minecraftworks.pvctrades;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;
import com.minecraftworks.pvctrades.route.Stop;

/**
 * Every game test's start: a new flat world with no map art collected and no shop deals, the mod in the
 * single-player test mode, paired, synced a cart of two trades (the near stop 20 blocks east, the far one in the
 * Nether) and the player facing east. Never reaches the real servers: the URLs are ports nothing listens on and the
 * sync messages are handed to the mod. Closing it turns the test mode off and unpairs.
 */
@SuppressWarnings("UnstableApiUsage")
record GameTestWorld(
        ClientGameTestContext context,
        TestSingleplayerContext singleplayer,
        PvcTradesClient.Running mod,
        Position start,
        Position near,
        Position far)
        implements AutoCloseable {
    static final String NEAR = "near";
    static final String FAR = "far";
    private static final Logger LOG = LoggerFactory.getLogger("pvctrades-gametest");

    /**
     * Runs a test in a new world, then closes it. A failure is kept for the end of the run ({@link GameTestResults})
     * so that the next tests still run.
     */
    static void run(ClientGameTestContext context, String test, Consumer<GameTestWorld> body) {
        LOG.info("Game test {}", test);
        try (GameTestWorld world = open(context)) {
            body.accept(world);
        } catch (RuntimeException | AssertionError e) {
            GameTestResults.failed(test, e);
            return;
        }
        GameTestResults.passed(test);
    }

    private static GameTestWorld open(ClientGameTestContext context) {
        PvcTradesClient.Running mod = PvcTradesClient.running;
        if (mod == null) {
            throw new AssertionError("The PVC Trades mod did not initialise");
        }
        TestSingleplayerContext singleplayer = context.worldBuilder().create();
        GameTestWorld world;
        try {
            singleplayer.getConnection().waitForChunksRender();
            world = at(context, singleplayer, mod);
        } catch (RuntimeException | AssertionError e) {
            singleplayer.close();
            throw e;
        }
        try {
            forgetMapArt();
            world.sync();
        } catch (RuntimeException | AssertionError e) {
            world.close();
            throw e;
        }
        return world;
    }

    /** The stops around the player's start. */
    private static GameTestWorld at(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PvcTradesClient.Running mod) {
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
        return new GameTestWorld(context, singleplayer, mod, start, near, far);
    }

    private void sync() {
        context.runOnClient(client -> {
            // Ports nothing listens on: the real servers are never reached
            mod.config().syncUrl = "http://127.0.0.1:9/";
            mod.config().historyUrl = "http://127.0.0.1:9/";
            // An earlier test's shops are not in this world
            mod.deals().accept(ShopDeals.EMPTY);
            // Single-player test mode, as the player turns it on (not paired yet: no connection)
            player(client).connection.sendCommand("pvctrades singleplayer");
        });
        if (!context.computeOnClient(client -> mod.config().singleplayer)) {
            throw new AssertionError("/pvctrades singleplayer did not turn the test mode on");
        }
        context.runOnClient(client -> {
            mod.config().token = "AAAAAAAAAAAAAAAAAAAAAA.BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB";
            mod.controller().message(GameTestDocuments.welcome(near, far));
        });
        // Facing east, towards the first stop: its marker is in view
        teleport(start.x(), start.y(), start.z(), -90, 0);
        context.waitTicks(5);
    }

    /** The test mode off and unpaired (the sync session forgotten), so the next test starts as this one did. */
    @Override
    public void close() {
        try {
            context.runOnClient(client -> {
                if (mod.config().singleplayer) {
                    mod.controller().setSingleplayer(false);
                }
                mod.controller().unpair();
                // What leaving the world does: the mod's DISCONNECT handler queues this with client.execute, but
                // Minecraft.disconnect drops queued tasks (dropAllTasks), so it may never run and the next world
                // would keep this one's map art
                mod.controller().left();
                mod.mapArt().left();
            });
        } finally {
            singleplayer.close();
        }
    }

    /**
     * Each test starts with no map art: the files of an earlier test's world would add their pictures. Deleted once in
     * the new world, not before: the last world's files are saved on the mod's own thread as it closes ({@link
     * MapArtController#left}), and the mod reads them only once the test mode is on.
     */
    private static void forgetMapArt() {
        Path folder = FabricLoader.getInstance().getConfigDir().resolve("pvctrades/map-art");
        if (!Files.exists(folder)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(folder)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete the map art of an earlier test", e);
        }
    }

    /** Moves the player, looking at a yaw and pitch in degrees. */
    void teleport(double x, double y, double z, double yaw, double pitch) {
        singleplayer
                .getServer()
                .runCommand(String.format(Locale.ROOT, "tp @a %.1f %.1f %.1f %.1f %.1f", x, y, z, yaw, pitch));
    }

    /** The player's place now. */
    Position position() {
        return context.computeOnClient(client -> PvcTradesClient.position(player(client)));
    }

    /** Runs a command as the player types it (the mod's client commands included). */
    void command(String command) {
        context.runOnClient(client -> player(client).connection.sendCommand(command));
    }

    /** Empties the chat: the screenshots show the HUD, not the lines of the test's start. */
    void clearChat() {
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
    }

    /** Hands the mod one shop's deals (Ann's, with a map named Shelf) at a place. */
    void acceptDeals(Position shop) {
        context.runOnClient(client -> mod.deals().accept(ShopDeals.parse(GameTestDocuments.shopDeals(shop))));
    }

    void assertRoute(List<String> expected) {
        List<String> keys = context.computeOnClient(
                client -> mod.controller().route().stream().map(Stop::key).toList());
        if (!keys.equals(expected)) {
            throw new AssertionError("Route " + keys + ", expected " + expected);
        }
    }

    static LocalPlayer player(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            throw new AssertionError("No player in the world");
        }
        return player;
    }

    /** A locked map of one colour with its top-left quarter in another (map colour ids, normal shade). */
    static int corneredMap(ServerLevel level, int background, int corner) {
        MapItemSavedData fresh = MapItemSavedData.createFresh(0, 0, (byte) 0, false, false, Level.OVERWORLD);
        for (int pixel = 0; pixel < fresh.colors.length; pixel++) {
            boolean topLeft = pixel % 128 < 64 && pixel / 128 < 64;
            fresh.colors[pixel] = (byte) ((topLeft ? corner : background) * 4 + 2);
        }
        MapId id = level.getFreeMapId();
        level.setMapData(id, fresh.locked());
        return id.id();
    }
}
