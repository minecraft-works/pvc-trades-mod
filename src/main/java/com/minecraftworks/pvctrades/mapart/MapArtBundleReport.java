package com.minecraftworks.pvctrades.mapart;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import com.minecraftworks.pvctrades.route.Position;

/**
 * The bundles of map art a listed shop sells: the body of the sync Worker's {@code POST /map-art/bundles}
 * (docs/sync-protocol.md in the web repository). The website shows a bundle that holds maps nobody sent a picture of
 * yet. Built with {@link #of}, which keeps it within the protocol's limits.
 *
 * @param x the shop's place as the shop deals give it
 * @param y the shop's place
 * @param z the shop's place
 * @param world {@code overworld}, {@code the_nether} or {@code the_end}
 * @param bundles 1–{@link #MAX_BUNDLES}, unique by type and name
 */
public record MapArtBundleReport(int x, int y, int z, String world, List<Bundle> bundles) {
    /** Most bundles in one request. */
    public static final int MAX_BUNDLES = 64;

    static final int MAX_NAME = 128;
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;

    /**
     * A bundle of any colour the shop's trade window offers.
     *
     * @param type as the feed writes it: {@code BUNDLE}, {@code RED_BUNDLE}…
     * @param name its custom name, empty for none
     * @param maps how many filled maps it holds (its slots' {@code parts})
     */
    public record Bundle(String type, String name, int maps) {}

    public MapArtBundleReport {
        bundles = List.copyOf(bundles);
    }

    /**
     * The report of a shop's bundles: those that hold a filled map, the name cut to {@value #MAX_NAME} characters,
     * the maps to 1–{@link Link#MAX_PARTS}, the first of each type and name, at most {@link #MAX_BUNDLES}.
     *
     * @param shop the listed shop's place as the shop deals give it
     * @return the report; its {@link #bundles()} empty when there is nothing to send
     */
    public static MapArtBundleReport of(Position shop, List<Bundle> offered) {
        List<Bundle> bundles = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Bundle bundle : offered) {
            if (bundles.size() == MAX_BUNDLES) {
                break;
            }
            String name = cut(bundle.name());
            if (bundle.maps() < 1 || !Link.isBundleType(bundle.type()) || !seen.add(bundle.type() + "\n" + name)) {
                continue;
            }
            bundles.add(new Bundle(bundle.type(), name, Math.min(bundle.maps(), Link.MAX_PARTS)));
        }
        return new MapArtBundleReport(
                block(shop.x()), Math.clamp(block(shop.y()), MIN_Y, MAX_Y), block(shop.z()), shop.world(), bundles);
    }

    /** Whether there is nothing to send. */
    public boolean isEmpty() {
        return bundles.isEmpty();
    }

    /** The shop it is about: a report replaces the last one of the same shop. */
    public String shopKey() {
        return x + "/" + y + "/" + z + "/" + world;
    }

    /** The request body: {@code { x, y, z, world, bundles: [{ type, name, maps }] }}. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        json.addProperty("world", world);
        JsonArray list = new JsonArray();
        for (Bundle bundle : bundles) {
            JsonObject item = new JsonObject();
            item.addProperty("type", bundle.type());
            item.addProperty("name", bundle.name());
            item.addProperty("maps", bundle.maps());
            list.add(item);
        }
        json.add("bundles", list);
        return json;
    }

    private static String cut(String text) {
        return text.length() <= MAX_NAME ? text : text.substring(0, MAX_NAME);
    }

    private static int block(double coordinate) {
        return (int) Math.floor(coordinate);
    }
}
