package com.minecraftworks.pvctrades;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import com.minecraftworks.pvctrades.mapart.FrameMemory;
import com.minecraftworks.pvctrades.mapart.MapArtCache;
import com.minecraftworks.pvctrades.mapart.MapColors;
import com.minecraftworks.pvctrades.mapart.Picture;
import com.minecraftworks.pvctrades.route.Position;

/**
 * The crowded market {@link FlightClientGameTest} flies through, east of the player's start: walls of framed maps,
 * maps on item displays, shopkeepers, thousands of listed shops, a cart of many stops, and a cache that already holds
 * the pictures and frames of a while on the server.
 */
final class FlightMarket {
    /** The flight's length east, blocks. */
    static final int LENGTH = 280;
    /** Flying a little over the ground: the walls and shopkeepers are at eye height. */
    static final int ALTITUDE = 2;

    static final int DISPLAYS = 64;
    static final int SHOPS = 3000;
    static final int STOPS = 50;

    private static final int WALLS = 14;
    private static final int WALL_SPACING = 20;
    private static final int WALL_WIDTH = 5;
    private static final int WALL_HEIGHT = 4;
    /** The walls' frames are this far south of the flight, facing it. */
    private static final int WALL_SIDE = 8;

    private static final int DISPLAY_SPACING = 4;
    /** Shops along the way (the rest are spread around): their shopkeepers are looked for every few ticks. */
    private static final int SHOPS_ON_THE_WAY = 100;

    private static final int SHOPKEEPERS = 30;
    /** The cache's pictures and frames from elsewhere on the server, before the flight. */
    private static final int KEPT_PICTURES = 3000;

    private static final int KEPT_FRAMES = 3500;
    /** Where they are: far from the market. */
    private static final int ELSEWHERE = 5000;

    private static final int MAP_SIZE = 128;
    /** Map colour ids used (of the game's ~60). */
    private static final int MAP_COLOURS = 50;

    private FlightMarket() {}

    /**
     * Walls of framed maps south of the flight, maps on item displays north of it (the walls' maps again: the client
     * knows their colours), and shopkeepers along the way.
     *
     * @return how many framed maps
     */
    static int build(GameTestWorld world, int x, int y, int z) {
        int frames = WALLS * WALL_WIDTH * WALL_HEIGHT;
        int[] maps = world.singleplayer().getServer().computeOnServer(server -> {
            int[] made = new int[frames];
            for (int i = 0; i < frames; i++) {
                made[i] = numberedMap(server.overworld(), i);
            }
            return made;
        });
        List<String> commands = new ArrayList<>();
        // The market's chunks stay loaded: the flight measures the mod, not the world being generated
        commands.add(String.format(Locale.ROOT, "forceload add %d %d %d %d", x - 32, z - 32, x + LENGTH + 32, z + 32));
        for (int wall = 0; wall < WALLS; wall++) {
            int left = x + 10 + wall * WALL_SPACING;
            commands.add(String.format(
                    Locale.ROOT,
                    "fill %d %d %d %d %d %d minecraft:stone",
                    left,
                    y,
                    z + WALL_SIDE + 1,
                    left + WALL_WIDTH - 1,
                    y + WALL_HEIGHT,
                    z + WALL_SIDE + 1));
            for (int column = 0; column < WALL_WIDTH; column++) {
                for (int row = 0; row < WALL_HEIGHT; row++) {
                    int map = maps[(wall * WALL_WIDTH + column) * WALL_HEIGHT + row];
                    commands.add(String.format(
                            Locale.ROOT,
                            "summon item_frame %d %d %d {Facing:2b,Fixed:1b,Item:{id:\"minecraft:filled_map\","
                                    + "count:1,components:{\"minecraft:map_id\":%d}}}",
                            left + column,
                            y + 1 + row,
                            z + WALL_SIDE,
                            map));
                }
            }
        }
        for (int i = 0; i < DISPLAYS; i++) {
            commands.add(String.format(
                    Locale.ROOT,
                    "summon item_display %d %d %d {item:{id:\"minecraft:filled_map\",count:1,"
                            + "components:{\"minecraft:map_id\":%d}}}",
                    x + 5 + i * DISPLAY_SPACING,
                    y + ALTITUDE + 1,
                    z - WALL_SIDE,
                    maps[i % maps.length]));
        }
        for (int i = 0; i < SHOPKEEPERS; i++) {
            Position shop = onTheWay(x, y, z, i);
            commands.add(String.format(
                    Locale.ROOT,
                    "summon villager %d %d %d {NoAI:1b,Silent:1b,Invulnerable:1b}",
                    (int) shop.x(),
                    (int) shop.y(),
                    (int) shop.z()));
        }
        world.singleplayer().getServer().runOnServer(server -> {
            for (String command : commands) {
                run(server, command);
            }
        });
        return frames;
    }

    private static void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    /** A locked map of its own: two colours in quarters, and its number in binary along the bottom row. */
    private static int numberedMap(ServerLevel level, int number) {
        MapItemSavedData fresh = MapItemSavedData.createFresh(0, 0, (byte) 0, false, false, Level.OVERWORLD);
        int background = 1 + number % MAP_COLOURS;
        int corner = 1 + (number * 7 + 13) % MAP_COLOURS;
        for (int pixel = 0; pixel < fresh.colors.length; pixel++) {
            int column = pixel % MAP_SIZE;
            int row = pixel / MAP_SIZE;
            int colour = column < MAP_SIZE / 2 && row < MAP_SIZE / 2 ? corner : background;
            if (row == MAP_SIZE - 1 && column < Integer.SIZE) {
                colour = ((number >> column) & 1) == 1 ? corner : background;
            }
            fresh.colors[pixel] = (byte) (colour * 4 + 2);
        }
        MapId id = level.getFreeMapId();
        level.setMapData(id, fresh.locked());
        return id.id();
    }

    /**
     * A player's cache after a while on the server: {@link #KEPT_PICTURES} pictures and {@link #KEPT_FRAMES} frames
     * seen elsewhere, so that saving it (every half a minute while something changes) costs what it costs in the game.
     *
     * @return the pictures in the cache now
     */
    static int fillCache(MapArtCache cache) {
        for (int i = 0; i < KEPT_PICTURES; i++) {
            byte[] colors = new byte[MAP_SIZE * MAP_SIZE];
            for (int pixel = 0; pixel < colors.length; pixel++) {
                int colour = pixel / MAP_SIZE == 0 && pixel < Integer.SIZE && ((i >> pixel) & 1) == 1 ? 2 : 1;
                colors[pixel] = (byte) ((colour + i % MAP_COLOURS) * 4 + 1);
            }
            String hash = MapColors.hash(colors);
            String name = i % 3 == 0 ? "" : "Art " + letters(i);
            int far = ELSEWHERE + i;
            cache.see(
                    new MapArtCache.Sighting(
                            hash,
                            1_000_000 + i,
                            name,
                            new Picture.Seen(Picture.Kind.FRAME, far, 70, far, Position.OVERWORLD)),
                    colors,
                    System.currentTimeMillis());
            if (i % 10 != 0) {
                // Most were sent long ago; a few wait
                cache.sent(hash, null, true, System.currentTimeMillis());
            }
            if (i < KEPT_FRAMES) {
                cache.rememberFrame(
                        new FrameMemory.Frame(
                                Position.OVERWORLD, far, 70, far, "north", 0, hash, 1_000_000 + i, name, 0),
                        System.currentTimeMillis());
            }
        }
        // Saved once, as a cache read from its files is: what the flight saves is what changed during it
        cache.save();
        return cache.pictures().size();
    }

    /** A number as letters, "a" to "zz…": names that make no series (NameHints) as numbers would. */
    private static String letters(int number) {
        StringBuilder text = new StringBuilder();
        int left = number;
        do {
            text.append((char) ('a' + left % 26));
            left /= 26;
        } while (left > 0);
        return text.toString();
    }

    /** The listed shops: some along the way, the rest spread over the market around it. */
    static List<Position> shops(int x, int y, int z) {
        List<Position> shops = new ArrayList<>();
        for (int i = 0; i < SHOPS_ON_THE_WAY; i++) {
            shops.add(onTheWay(x, y, z, i));
        }
        int side = (int) Math.ceil(Math.sqrt(SHOPS - SHOPS_ON_THE_WAY));
        for (int i = 0; shops.size() < SHOPS; i++) {
            shops.add(new Position(
                    x - 100 + (i % side) * (LENGTH + 200) / side,
                    y,
                    z - 150 + (i / side) * 300 / side,
                    Position.OVERWORLD));
        }
        return shops;
    }

    /** A shop along the way, a few blocks north of the flight. */
    private static Position onTheWay(int x, int y, int z, int i) {
        return new Position(x + 3 + i * LENGTH / SHOPS_ON_THE_WAY, y, z - 3, Position.OVERWORLD);
    }

    /** The cart's stops, spread over the market and beyond. */
    static List<Position> stops(int x, int y, int z) {
        List<Position> stops = new ArrayList<>();
        for (int i = 0; i < STOPS; i++) {
            // Spread without a pattern the route would follow: the golden angle around the market's middle
            double angle = i * 2.39996;
            double radius = 30 + i * 6;
            stops.add(new Position(
                    Math.floor(x + LENGTH / 2.0 + radius * Math.cos(angle)),
                    y,
                    Math.floor(z + radius * Math.sin(angle)),
                    Position.OVERWORLD));
        }
        return stops;
    }
}
