package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapPlace;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.mapart.Piece;
import com.minecraftworks.pvctrades.route.Position;

/**
 * What map art is collected beyond locked maps in frames: maps shown by item displays, and unlocked maps; and a rare
 * block placed nearby (a dragon egg), for the Collectables page.
 */
@SuppressWarnings("UnstableApiUsage")
public final class MapArtCollectionClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        GameTestWorld.run(context, "map art collection", world -> {
            world.clearChat();
            Position here = world.position();
            world.acceptDeals(new Position(
                    Math.floor(here.x()) + 6, Math.floor(here.y()), Math.floor(here.z()), Position.OVERWORLD));
            mapArtDisplays(world, here);
            mapArtUnlocked(world, here);
            placedDragonEgg(world, here);
        });
    }

    /**
     * A dragon egg placed as a block, a few chunks away: found among the chunk sections whose palette holds one, and
     * queued for the Collectables page with where it stands, plain as it is.
     */
    private static void placedDragonEgg(GameTestWorld world, Position here) {
        ClientGameTestContext context = world.context();
        PvcTradesClient.Running mod = world.mod();
        BlockPos egg = BlockPos.containing(here.x() + 40, here.y(), here.z() - 20);
        world.singleplayer().getServer().runOnServer(server -> {
            server.overworld().setBlockAndUpdate(egg, Blocks.DRAGON_EGG.defaultBlockState());
        });
        MapPlace expected = new MapPlace(egg.getX(), egg.getY(), egg.getZ(), Position.OVERWORLD);
        context.waitFor(
                client -> mod.mapArt().collectablesWaiting().stream()
                        .anyMatch(entry -> entry.item().type().equals("DRAGON_EGG")
                                && entry.item().lore().isEmpty()
                                && expected.equals(entry.place())),
                600);
    }

    /**
     * Maps a server shows large with item displays, as in the art district ("RickMap: Bottom Left" about 3 × 3 blocks):
     * each is collected like a framed map, at the display's block, but never joined as a wall; their names make the
     * larger picture. The screenshot shows them.
     */
    private static void mapArtDisplays(GameTestWorld world, Position here) {
        ClientGameTestContext context = world.context();
        TestSingleplayerContext singleplayer = world.singleplayer();
        PvcTradesClient.Running mod = world.mod();
        String[] places = {"Top Left", "Top Right", "Bottom Left", "Bottom Right"};
        int[] ids = singleplayer.getServer().computeOnServer(server -> new int[] {
            GameTestWorld.corneredMap(server.overworld(), 5, 12),
            GameTestWorld.corneredMap(server.overworld(), 6, 13),
            GameTestWorld.corneredMap(server.overworld(), 7, 14),
            GameTestWorld.corneredMap(server.overworld(), 9, 15)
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
                throw new AssertionError("The RickMap names don't make the 2 × 2 picture: " + rick.layout());
            }
        });
        world.teleport(here.x(), here.y(), here.z(), -60, -10);
        context.waitTicks(5);
        context.takeScreenshot("pvctrades-map-art-displays");
    }

    /**
     * Older shops hang map art that was never locked, plazas walls of area maps: every unlocked map in a frame is
     * collected (named or not) and its frame remembered, an unnamed one in the inventory (an explorer's map in use)
     * isn't, and when a hung map changes its new picture takes the old one's place.
     */
    private static void mapArtUnlocked(GameTestWorld world, Position here) {
        ClientGameTestContext context = world.context();
        TestSingleplayerContext singleplayer = world.singleplayer();
        PvcTradesClient.Running mod = world.mod();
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
}
