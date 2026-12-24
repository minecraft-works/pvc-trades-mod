package com.minecraftworks.pvctrades.deals;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.minecraftworks.pvctrades.route.Position;

/**
 * Every shopkeeper the website knows, by block: the shops of the shop deals and the closed ones (nothing tradable).
 * Tells whether a shopkeeper in the game is one of them by the rule of {@code ShopReport.listedShop}: within a block,
 * two in height, in the same world. Immutable.
 */
public final class KnownShops {
    public static final KnownShops NONE = new KnownShops(ShopDeals.EMPTY);

    /** A shop this close (blocks, in x and z) is the same shopkeeper, as the shops Worker counts it. */
    private static final int SAME_PLACE_XZ = 1;
    /** …and this close in height. */
    private static final int SAME_PLACE_Y = 2;

    /** By world, then by column (x, z): the heights of its shops. */
    private final Map<String, Map<Long, int[]>> columns = new HashMap<>();

    public KnownShops(ShopDeals deals) {
        Map<String, Map<Long, List<Integer>>> building = new HashMap<>();
        List<Position> places = new ArrayList<>(deals.closed());
        for (ShopDeals.Shop shop : deals.shops()) {
            places.add(shop.place());
        }
        for (Position place : places) {
            building.computeIfAbsent(place.world(), world -> new HashMap<>())
                    .computeIfAbsent(column(block(place.x()), block(place.z())), key -> new ArrayList<>())
                    .add(block(place.y()));
        }
        building.forEach((world, byColumn) -> {
            Map<Long, int[]> packed = new HashMap<>();
            byColumn.forEach((key, heights) ->
                    packed.put(key, heights.stream().mapToInt(Integer::intValue).toArray()));
            columns.put(world, packed);
        });
    }

    /** Whether a known shop stands at a shopkeeper's place: within a block, two in height. */
    public boolean knows(Position place) {
        Map<Long, int[]> world = columns.get(place.world());
        if (world == null) {
            return false;
        }
        int x = block(place.x());
        int y = block(place.y());
        int z = block(place.z());
        for (int dx = -SAME_PLACE_XZ; dx <= SAME_PLACE_XZ; dx++) {
            for (int dz = -SAME_PLACE_XZ; dz <= SAME_PLACE_XZ; dz++) {
                int[] heights = world.get(column(x + dx, z + dz));
                if (heights == null) {
                    continue;
                }
                for (int height : heights) {
                    if (Math.abs(height - y) <= SAME_PLACE_Y) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Whether two places are the same shopkeeper's: within a block, two in height, in the same world. */
    public static boolean samePlace(Position a, Position b) {
        return a.world().equals(b.world())
                && Math.abs(block(a.x()) - block(b.x())) <= SAME_PLACE_XZ
                && Math.abs(block(a.z()) - block(b.z())) <= SAME_PLACE_XZ
                && Math.abs(block(a.y()) - block(b.y())) <= SAME_PLACE_Y;
    }

    private static int block(double coordinate) {
        return (int) Math.floor(coordinate);
    }

    private static long column(int x, int z) {
        return ((long) x << Integer.SIZE) | (z & 0xFFFF_FFFFL);
    }
}
