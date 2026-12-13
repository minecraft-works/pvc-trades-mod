package com.minecraftworks.pvctrades;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.mapart.Link;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapArtNotice;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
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
    /** Long enough for the 5 seconds at a stop, however fast the test ticks. */
    private static final int ARRIVAL_TICKS = 20 * 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        PvcTradesClient.Running mod = PvcTradesClient.running;
        if (mod == null) {
            throw new AssertionError("The PVC Trades mod did not initialise");
        }
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            singleplayer.getConnection().waitForChunksRender();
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
            // Reached after 5 seconds there (the client's clock), not at once
            context.waitTicks(5);
            assertRoute(context, mod, List.of(NEAR, FAR));
            context.waitFor(client -> mod.controller().route().size() == 1, ARRIVAL_TICKS);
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
            // Turned right until the stop is 127° to the left, behind: an arrow on the left edge, never a
            // square on the right (26.x's reversed depth projects a point behind as if in view, mirrored)
            for (int turn : new int[] {127, -127}) {
                singleplayer
                        .getServer()
                        .runCommand(String.format(
                                Locale.ROOT,
                                "tp @a %.1f %.1f %.1f %.1f 0",
                                arrived.x(),
                                arrived.y(),
                                arrived.z(),
                                yaw + turn));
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

            mapArt(context, singleplayer, mod, here);
            mapArtWall(context, singleplayer, mod, here);
            mapArtDisplays(context, singleplayer, mod, here);
            mapArtUnlocked(context, singleplayer, mod, here);

            // The settings screen opens by command, and its settings apply at once
            context.runOnClient(client -> player(client).connection.sendCommand("pvctrades settings"));
            context.waitForScreen(SettingsScreen.class);
            context.takeScreenshot("pvctrades-settings");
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

    /**
     * A larger picture: two locked maps side by side on a wall ahead, the right one turned a quarter in its frame,
     * are one piece read from the left as the player sees it. The screenshot shows the wall and the list's preview
     * of it: the right map's yellow corner must be at its top right in both (turned clockwise).
     */
    private static void mapArtWall(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PvcTradesClient.Running mod,
            Position here) {
        // Blue with a yellow top-left corner, and white with a red one
        int[] ids = singleplayer.getServer().computeOnServer(server ->
                new int[] {corneredMap(server.overworld(), 25, 18), corneredMap(server.overworld(), 8, 28)});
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
        singleplayer
                .getServer()
                .runCommand(String.format(Locale.ROOT, "tp @a %.1f %.1f %.1f -90 -40", here.x(), here.y(), here.z()));
        context.waitTicks(5);
        context.takeScreenshot("pvctrades-map-art-wall");
        context.runOnClient(client -> player(client).connection.sendCommand("pvctrades maps"));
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
        singleplayer
                .getServer()
                .runCommand(String.format(Locale.ROOT, "tp @a %.1f %.1f %.1f -90 0", here.x(), here.y(), here.z()));
    }

    /**
     * Maps a server shows large with item displays, as in the art district ("RickMap: Bottom Left" about 3 ? 3 blocks):
     * each is collected like a framed map, at the display's block, but never joined as a wall; their names make the
     * larger picture. The screenshot shows them.
     */
    private static void mapArtDisplays(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PvcTradesClient.Running mod,
            Position here) {
        String[] places = {"Top Left", "Top Right", "Bottom Left", "Bottom Right"};
        int[] ids = singleplayer.getServer().computeOnServer(server -> new int[] {
            corneredMap(server.overworld(), 5, 12),
            corneredMap(server.overworld(), 6, 13),
            corneredMap(server.overworld(), 7, 14),
            corneredMap(server.overworld(), 9, 15)
        });
        int x = (int) Math.floor(here.x()) + 8;
        int y = (int) Math.floor(here.y()) + 2;
        int z = (int) Math.floor(here.z()) - 6;
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel level = server.overworld();
            for (int i = 0; i < ids.length; i++) {
                // Spread out: nothing about where they stand says how they go together
                ItemStack map = new ItemStack(Items.FILLED_MAP);
                map.set(DataComponents.MAP_ID, new MapId(ids[i]));
                map.set(DataComponents.CUSTOM_NAME, Component.literal("RickMap: " + places[i]));
                Display.ItemDisplay display = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
                display.setItemStack(map.copy());
                display.setPos(x + 0.5, y + (i / 2) * 4 + 0.5, z + (i % 2) * 5 + 0.5);
                level.addFreshEntity(display);
                // A vanilla server sends a map's colours for frames and inventories, not for displays: the client
                // gets them here, as it would from any copy it saw
                server.getPlayerList()
                        .getPlayers()
                        .forEach(player -> player.getInventory().add(map.copy()));
            }
        });
        context.waitFor(
                client -> {
                    MapArtCache cache = mod.mapArt().cache();
                    return cache != null
                            && cache.pictures().stream()
                                            .filter(picture -> picture.name().startsWith("RickMap: "))
                                            .count()
                                    == places.length
                            && cache.pieces().stream()
                                    .anyMatch(piece -> piece.name().equals("RickMap"))
                            && cache.pictures().stream()
                                    .filter(picture -> picture.name().startsWith("RickMap: "))
                                    .allMatch(picture -> picture.seen().kind() == Picture.Kind.FRAME);
                },
                600);
        singleplayer.getServer().runCommand("clear @a minecraft:filled_map");
        context.runOnClient(client -> {
            MapArtCache cache = Objects.requireNonNull(mod.mapArt().cache());
            for (int i = 0; i < ids.length; i++) {
                Picture picture = Objects.requireNonNull(cache.byMapId(ids[i]));
                Picture.Seen expected =
                        new Picture.Seen(Picture.Kind.FRAME, x, y + (i / 2) * 4, z + (i % 2) * 5, Position.OVERWORLD);
                if (!picture.seen().equals(expected) || !picture.name().equals("RickMap: " + places[i])) {
                    throw new AssertionError("The display's map is not kept at its place: " + picture.seen());
                }
                if (!cache.frames()
                        .near(Position.OVERWORLD, expected.x(), expected.y(), expected.z(), 1)
                        .isEmpty()) {
                    throw new AssertionError("A display was taken for an item frame of a wall");
                }
            }
            Piece rick = cache.pieces().stream()
                    .filter(piece -> piece.name().equals("RickMap"))
                    .findFirst()
                    .orElseThrow();
            List<Piece.@Nullable Cell> cells = new ArrayList<>();
            for (int id : ids) {
                cells.add(
                        new Piece.Cell(Objects.requireNonNull(cache.byMapId(id)).hash(), 0));
            }
            if (rick.source() != Piece.Source.NAME || !rick.layout().equals(new Piece.Layout(2, 2, cells))) {
                throw new AssertionError("The RickMap names don't make the 2 ? 2 picture: " + rick.layout());
            }
        });
        singleplayer
                .getServer()
                .runCommand(String.format(Locale.ROOT, "tp @a %.1f %.1f %.1f -60 -10", here.x(), here.y(), here.z()));
        context.waitTicks(5);
        context.takeScreenshot("pvctrades-map-art-displays");
    }

    /**
     * Older shops hang map art that was never locked, plazas walls of area maps: every unlocked map in a frame is
     * collected (named or not) and its frame remembered, an unnamed one in the inventory (an explorer's map in use)
     * isn't, and when a hung map changes its new picture takes the old one's place.
     */
    private static void mapArtUnlocked(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PvcTradesClient.Running mod,
            Position here) {
        int[] ids = singleplayer.getServer().computeOnServer(server -> {
            int[] made = new int[3];
            for (int map = 0; map < made.length; map++) {
                MapItemSavedData fresh = MapItemSavedData.createFresh(0, 0, (byte) 0, false, false, Level.OVERWORLD);
                for (int pixel = 0; pixel < fresh.colors.length; pixel++) {
                    fresh.colors[pixel] = (byte) ((pixel % 128 / 16 + map * 9 + 20) * 4 + 1);
                }
                MapId id = server.overworld().getFreeMapId();
                server.overworld().setMapData(id, fresh);
                made[map] = id.id();
            }
            return made;
        });
        int x = (int) Math.floor(here.x()) + 3;
        int y = (int) Math.floor(here.y()) + 6;
        int z = (int) Math.floor(here.z());
        String[] items = {
            "{id:\"minecraft:filled_map\",count:1,components:{\"minecraft:map_id\":" + ids[0]
                    + ",\"minecraft:custom_name\":\"Old Shop Art\"}}",
            "{id:\"minecraft:filled_map\",count:1,components:{\"minecraft:map_id\":" + ids[1] + "}}"
        };
        for (int i = 0; i < items.length; i++) {
            singleplayer
                    .getServer()
                    .runCommand(String.format(
                            Locale.ROOT,
                            "summon item_frame %d %d %d {Facing:4b,Fixed:1b,Item:%s}",
                            x,
                            y,
                            z - 3 - 3 * i,
                            items[i]));
        }
        singleplayer.getServer().runCommand("give @a filled_map[map_id=" + ids[2] + "] 1");
        context.waitFor(
                client -> {
                    MapArtCache cache = Objects.requireNonNull(mod.mapArt().cache());
                    return cache.byMapId(ids[0]) != null && cache.byMapId(ids[1]) != null;
                },
                600);
        context.waitTicks(40);
        String before = context.computeOnClient(client -> {
            MapArtCache cache = Objects.requireNonNull(mod.mapArt().cache());
            if (!cache.frames().has(Position.OVERWORLD, x, y, z - 6, "west")) {
                throw new AssertionError("The unnamed unlocked map's frame is not remembered for walls");
            }
            if (cache.byMapId(ids[2]) != null) {
                throw new AssertionError("An unnamed unlocked map in the inventory was collected");
            }
            Picture named = Objects.requireNonNull(cache.byMapId(ids[0]));
            if (!named.isUnlocked() || !named.name().equals("Old Shop Art")) {
                throw new AssertionError("The named unlocked map is not kept as such: " + named.name());
            }
            return named.hash();
        });
        // The build the map shows changed: the server sends the new colours to those who see the frame
        singleplayer.getServer().runOnServer(server -> {
            MapItemSavedData data = Objects.requireNonNull(server.overworld().getMapData(new MapId(ids[0])));
            for (int pixel = 0; pixel < 64; pixel++) {
                data.setColor(pixel, pixel, (byte) (30 * 4 + 2));
            }
        });
        context.waitFor(
                client -> {
                    Picture now = Objects.requireNonNull(mod.mapArt().cache()).byMapId(ids[0]);
                    return now != null && !now.hash().equals(before);
                },
                600);
        context.runOnClient(client -> {
            MapArtCache cache = Objects.requireNonNull(mod.mapArt().cache());
            if (cache.picture(before) != null) {
                throw new AssertionError("The changed map's old picture is still kept beside its new one");
            }
        });
    }

    /** A locked map of one colour with its top-left quarter in another (map colour ids, normal shade). */
    private static int corneredMap(ServerLevel level, int background, int corner) {
        MapItemSavedData fresh = MapItemSavedData.createFresh(0, 0, (byte) 0, false, false, Level.OVERWORLD);
        for (int pixel = 0; pixel < fresh.colors.length; pixel++) {
            boolean topLeft = pixel % 128 < 64 && pixel / 128 < 64;
            fresh.colors[pixel] = (byte) ((topLeft ? corner : background) * 4 + 2);
        }
        MapId id = level.getFreeMapId();
        level.setMapData(id, fresh.locked());
        return id.id();
    }

    private static LocalPlayer player(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            throw new AssertionError("No player in the world");
        }
        return player;
    }

    /**
     * Map art: a named locked map in the inventory and an unnamed one in an item frame ahead are collected, the
     * named one is linked to the shop ahead that sells a filled map of that name, the chat tells, and
     * {@code /pvctrades maps} shows them.
     */
    private static void mapArt(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PvcTradesClient.Running mod,
            Position here) {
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

        context.runOnClient(client -> player(client).connection.sendCommand("pvctrades maps"));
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
        JsonObject map = offer("Shelf", 1, "Diamond block", 1, null, null);
        map.addProperty("type", "FILLED_MAP");
        map.addProperty("name", "Shelf");
        offers.add(map);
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
