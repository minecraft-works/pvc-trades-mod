package com.minecraftworks.pvctrades.deals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.minecraftworks.pvctrades.route.Position;

/**
 * The shops of a document by where they are: {@link DealText#nearby} looks only at the shops of the cells around the
 * player instead of at every shop of the server (thousands, every few ticks), with the same result. Immutable.
 */
public final class ShopIndex {
    /** A cell's side, blocks. */
    static final int CELL = 16;

    private static final int CELL_SHIFT = 4;

    private final List<ShopDeals.Shop> shops;
    /** By world, then by cell: the indices of its shops in {@link #shops}, in order. */
    private final Map<String, Map<Long, int[]>> cells = new HashMap<>();

    public ShopIndex(List<ShopDeals.Shop> shops) {
        this.shops = List.copyOf(shops);
        Map<String, Map<Long, List<Integer>>> building = new HashMap<>();
        for (int i = 0; i < this.shops.size(); i++) {
            Position place = this.shops.get(i).place();
            building.computeIfAbsent(place.world(), world -> new HashMap<>())
                    .computeIfAbsent(cell(cell(place.x()), cell(place.z())), key -> new ArrayList<>())
                    .add(i);
        }
        building.forEach((world, byCell) -> {
            Map<Long, int[]> packed = new HashMap<>();
            byCell.forEach((key, indices) ->
                    packed.put(key, indices.stream().mapToInt(Integer::intValue).toArray()));
            cells.put(world, packed);
        });
    }

    /** {@link DealText#nearby} of this index's shops. */
    public List<DealText.Nearby> nearby(Position player, double radius, int max) {
        Map<Long, int[]> world = cells.get(player.world());
        if (world == null) {
            return DealText.nearby(List.of(), player, radius, max);
        }
        // One block beyond: a shop's place is its block's corner, measured from the block's middle
        int fromX = cell(player.x() - radius - 1);
        int toX = cell(player.x() + radius + 1);
        int fromZ = cell(player.z() - radius - 1);
        int toZ = cell(player.z() + radius + 1);
        List<int[]> found = new ArrayList<>();
        int count = 0;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                int[] indices = world.get(cell(x, z));
                if (indices != null) {
                    found.add(indices);
                    count += indices.length;
                }
            }
        }
        int[] all = new int[count];
        int at = 0;
        for (int[] indices : found) {
            System.arraycopy(indices, 0, all, at, indices.length);
            at += indices.length;
        }
        // The document's order, as DealText.nearby keeps it among shops as near
        Arrays.sort(all);
        List<ShopDeals.Shop> around = new ArrayList<>(count);
        for (int index : all) {
            around.add(shops.get(index));
        }
        return DealText.nearby(around, player, radius, max);
    }

    private static int cell(double coordinate) {
        return (int) Math.floor(coordinate) >> CELL_SHIFT;
    }

    private static long cell(int x, int z) {
        return ((long) x << Integer.SIZE) | (z & 0xFFFF_FFFFL);
    }
}
