package com.minecraftworks.pvctrades;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;

import com.minecraftworks.pvctrades.client.screen.MapArtScreen;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtNotice;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.route.Position;

/**
 * Map art found, told and listed: two maps are collected, linked to a shop, the HUD and the chat say so and
 * {@code /pvctrades maps} lists them; then a larger picture on a wall joins the list as one line.
 */
@SuppressWarnings("UnstableApiUsage")
public final class MapArtListClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        GameTestWorld.run(context, "map art list", world -> {
            world.clearChat();
            Position here = world.position();
            world.acceptDeals(new Position(
                    Math.floor(here.x()) + 6, Math.floor(here.y()), Math.floor(here.z()), Position.OVERWORLD));
            mapArt(world, here);
            mapArtWall(world, here);
        });
    }

    /**
     * Map art: a named locked map in the inventory and an unnamed one in an item frame ahead are collected, the
     * named one is linked to the shop ahead that sells a filled map of that name, the chat tells, and
     * {@code /pvctrades maps} shows them.
     */
    private static void mapArt(GameTestWorld world, Position here) {
        ClientGameTestContext context = world.context();
        TestSingleplayerContext singleplayer = world.singleplayer();
        PvcTradesClient.Running mod = world.mod();
        int[] ids = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            int[] made = new int[2];
            for (int map = 0; map < made.length; map++) {
                MapItemSavedData fresh = MapItemSavedData.createFresh(0, 0, (byte) 0, false, false, Level.OVERWORLD);
                for (int pixel = 0; pixel < fresh.colors.length; pixel++) {
                    int band = (pixel / 128 / 8 + pixel % 128 / 8 + map * 5) % 61;
                    fresh.colors[pixel] = (byte) ((band + 1) * 4 + 2);
                }
                MapId id = level.getFreeMapId();
                level.setMapData(id, fresh.locked());
                made[map] = id.id();
            }
            return made;
        });
        singleplayer.getServer().runCommand("give @a filled_map[map_id=" + ids[0] + ",custom_name=\"Shelf\"] 1");
        singleplayer
                .getServer()
                .runCommand(String.format(
                        Locale.ROOT,
                        "summon item_frame %d %d %d {Facing:4b,Fixed:1b,Item:{id:\"minecraft:filled_map\",count:1,"
                                + "components:{\"minecraft:map_id\":%d}}}",
                        (int) Math.floor(here.x()) + 3,
                        (int) Math.floor(here.y()) + 1,
                        (int) Math.floor(here.z()),
                        ids[1]));
        context.waitFor(
                client -> {
                    MapArtCache cache = mod.mapArt().cache();
                    return cache != null && cache.pictures().size() == 2;
                },
                600);
        // Saved: the corner says so for a few seconds
        String found = context.computeOnClient(client -> mod.mapArt().foundLine());
        if (found == null || !found.startsWith("Map art: +")) {
            throw new AssertionError("No \"found\" line after collecting: " + found);
        }
        context.takeScreenshot("pvctrades-map-art-found");
        Picture shelf = context.computeOnClient(
                client -> Objects.requireNonNull(mod.mapArt().cache()).pictures().stream()
                        .filter(picture -> picture.name().equals("Shelf"))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("The named map was not collected")));
        Link link = shelf.link();
        if (link == null || !link.name().equals("Shelf") || link.source() != Link.Source.NAME) {
            throw new AssertionError("The named map is not linked to the shop's Shelf: " + link);
        }
        // The notice waits 5 s for more pictures; the clock is the wall clock
        long told = System.currentTimeMillis() + MapArtNotice.WAIT_MS + 2_000;
        context.waitFor(client -> System.currentTimeMillis() >= told, 1_200);
        context.takeScreenshot("pvctrades-map-art-notice");

        world.command("pvctrades maps");
        context.waitForScreen(MapArtScreen.class);
        context.waitTicks(2);
        context.takeScreenshot("pvctrades-map-art-gallery");
        // Paired in test mode: the pictures go to the send queue (a port nobody listens on); the header follows it
        if (!context.computeOnClient(client -> mod.mapArt().progress().active())) {
            throw new AssertionError("The list's header shows no sending: "
                    + context.computeOnClient(client -> mod.mapArt().progress()));
        }
        context.runOnClient(client -> {
            client.gui.setScreen(null);
            Objects.requireNonNull(mod.mapArt().cache()).save();
        });
        Path index = FabricLoader.getInstance().getConfigDir().resolve("pvctrades/map-art/singleplayer/index.json");
        context.waitFor(client -> Files.exists(index), 200);
    }

    /**
     * A larger picture: two locked maps side by side on a wall ahead, the right one turned a quarter in its frame,
     * are one piece read from the left as the player sees it. The screenshot shows the wall and the list's preview
     * of it: the right map's yellow corner must be at its top right in both (turned clockwise).
     */
    private static void mapArtWall(GameTestWorld world, Position here) {
        ClientGameTestContext context = world.context();
        TestSingleplayerContext singleplayer = world.singleplayer();
        PvcTradesClient.Running mod = world.mod();
        // Blue with a yellow top-left corner, and white with a red one
        int[] ids = singleplayer.getServer().computeOnServer(server -> new int[] {
            GameTestWorld.corneredMap(server.overworld(), 25, 18), GameTestWorld.corneredMap(server.overworld(), 8, 28)
        });
        int x = (int) Math.floor(here.x()) + 3;
        int y = (int) Math.floor(here.y()) + 3;
        int z = (int) Math.floor(here.z());
        // Facing west, seen by a player looking east: south (+z) is on the right
        for (int i = 0; i < ids.length; i++) {
            singleplayer
                    .getServer()
                    .runCommand(String.format(
                            Locale.ROOT,
                            "summon item_frame %d %d %d {Facing:4b,Fixed:1b,ItemRotation:%db,"
                                    + "Item:{id:\"minecraft:filled_map\",count:1,components:{\"minecraft:map_id\":%d}}}",
                            x,
                            y,
                            z + i,
                            i,
                            ids[i]));
        }
        context.waitFor(
                client -> {
                    MapArtCache cache = mod.mapArt().cache();
                    return cache != null && !cache.pieces().isEmpty();
                },
                600);
        List<Piece.Cell> expected = context.computeOnClient(client -> {
            MapArtCache cache = Objects.requireNonNull(mod.mapArt().cache());
            return List.of(
                    new Piece.Cell(Objects.requireNonNull(cache.byMapId(ids[0])).hash(), 0),
                    new Piece.Cell(Objects.requireNonNull(cache.byMapId(ids[1])).hash(), 1));
        });
        Piece piece = context.computeOnClient(
                client -> Objects.requireNonNull(mod.mapArt().cache()).pieces().getFirst());
        if (piece.layout().width() != 2
                || piece.layout().height() != 1
                || !piece.layout().cells().equals(expected)) {
            throw new AssertionError("The wall is not read left to right with its rotation: " + piece.layout());
        }
        world.teleport(here.x(), here.y(), here.z(), -90, -40);
        context.waitTicks(5);
        context.takeScreenshot("pvctrades-map-art-wall");
        world.command("pvctrades maps");
        context.waitForScreen(MapArtScreen.class);
        context.waitTicks(2);
        context.takeScreenshot("pvctrades-map-art-gallery-wall");
        // The two pictures of before and the wall, whose maps aren't listed again
        int rows = context.computeOnClient(
                client -> ((MapArtScreen) Objects.requireNonNull(client.gui.screen())).shownRows());
        if (rows != 3) {
            throw new AssertionError("The map art list shows " + rows + " lines, not 3");
        }
        context.runOnClient(client -> client.gui.setScreen(null));
        world.teleport(here.x(), here.y(), here.z(), -90, 0);
    }
}
