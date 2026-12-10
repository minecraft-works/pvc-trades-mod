package com.minecraftworks.pvctrades.report;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.deals.ShopDeals;
import com.minecraftworks.pvctrades.route.Position;

/**
 * A server shop the player opened in the game, with every trade its window offered: the body of the
 * sync Worker's {@code POST /shops} (docs/sync-protocol.md in the web repository). The Worker merges it
 * into the admin shops everybody sees; values are cut to the protocol's limits here, and a body that would
 * be too large holds fewer trades, so a long lore never gets a report refused.
 *
 * @param name the shopkeeper's name tag
 * @param x the shopkeeper's block
 * @param y the shopkeeper's block
 * @param z the shopkeeper's block
 * @param world {@code overworld}, {@code the_nether} or {@code the_end}
 * @param trades the window's trades, in its order
 */
public record ShopReport(String name, int x, int y, int z, String world, List<Trade> trades) {
    /** Most trades in one report. */
    public static final int MAX_TRADES = 64;

    /** Largest body, in bytes: the Worker refuses anything over 16,384. */
    static final int MAX_BODY_BYTES = 16_000;

    private static final int MAX_NAME = 64;
    private static final int MAX_ITEM_NAME = 128;
    private static final int MAX_TYPE = 64;
    private static final int MAX_LORE_LINES = 16;
    private static final int MAX_LORE_LINE = 256;
    private static final int MAX_ENCHANTMENTS = 16;
    private static final int MAX_LEVEL = 255;
    private static final int MAX_AMOUNT = 999;
    private static final int MAX_COSTS = 2;
    private static final int MIN_Y = -64;
    private static final int MAX_Y = 320;
    /** A listed shop this close (blocks, in x and z) is the same shopkeeper, as the Worker counts it. */
    private static final double SAME_PLACE_XZ = 1;
    /** …and this close in height. */
    private static final double SAME_PLACE_Y = 2;

    /**
     * An item as the shop feed writes it.
     *
     * @param type item id without namespace, in capitals: {@code PAPER}
     * @param name custom name as plain text, empty for none
     * @param lore lore lines as plain text
     * @param enchant enchantment id to level: {@code minecraft:efficiency}
     * @param amount how many
     */
    public record Item(String type, String name, List<String> lore, Map<String, Integer> enchant, int amount) {
        JsonObject toJson() {
            JsonObject json = new JsonObject();
            json.addProperty("type", type);
            json.addProperty("name", cut(name, MAX_ITEM_NAME));
            if (!lore.isEmpty()) {
                JsonArray lines = new JsonArray();
                lore.stream().limit(MAX_LORE_LINES).forEach(line -> lines.add(cut(line, MAX_LORE_LINE)));
                json.add("lore", lines);
            }
            if (!enchant.isEmpty()) {
                JsonObject levels = new JsonObject();
                enchant.entrySet().stream()
                        .limit(MAX_ENCHANTMENTS)
                        .forEach(entry ->
                                levels.addProperty(entry.getKey(), Math.clamp(entry.getValue(), 1, MAX_LEVEL)));
                json.add("enchant", levels);
            }
            json.addProperty("amount", Math.clamp(amount, 1, MAX_AMOUNT));
            return json;
        }

        Item withoutLore() {
            return new Item(type, name, List.of(), enchant, amount);
        }
    }

    /**
     * One trade: what you hand over and what you get.
     *
     * @param costs one or two items
     * @param result what you get
     */
    public record Trade(List<Item> costs, Item result) {
        JsonObject toJson() {
            JsonObject json = new JsonObject();
            JsonArray items = new JsonArray();
            costs.stream().limit(MAX_COSTS).forEach(cost -> items.add(cost.toJson()));
            json.add("costs", items);
            json.add("result", result.toJson());
            return json;
        }

        Trade withoutLore() {
            return new Trade(costs.stream().map(Item::withoutLore).toList(), result.withoutLore());
        }
    }

    /** The request body: trades without a cost are left out, as the Worker would refuse them. */
    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("name", cut(name.strip(), MAX_NAME));
        json.addProperty("x", x);
        json.addProperty("y", Math.clamp(y, MIN_Y, MAX_Y));
        json.addProperty("z", z);
        json.addProperty("world", world);
        JsonArray list = new JsonArray();
        json.add("trades", list);
        // The Worker refuses a larger body: send the trades that fit, a lone oversized one without its lore
        for (Trade trade : sent()) {
            list.add(trade.toJson());
            if (bytes(json) <= MAX_BODY_BYTES) {
                continue;
            }
            list.remove(list.size() - 1);
            if (list.isEmpty()) {
                list.add(trade.withoutLore().toJson());
            }
            break;
        }
        return json;
    }

    /** Whether there is anything to send: a name and a trade with a cost. */
    public boolean isComplete() {
        return !name.isBlank() && !sent().isEmpty();
    }

    /** e.g. "Megatron (2 trades)": the trades the body holds. */
    public String describe() {
        int count = toJson().getAsJsonArray("trades").size();
        return name.strip() + " (" + count + (count == 1 ? " trade)" : " trades)");
    }

    /**
     * The protocol's item type of a registered item name.
     *
     * @param registeredName e.g. {@code minecraft:paper}
     * @return e.g. {@code PAPER}; only capitals, digits and underscores
     */
    public static String itemType(String registeredName) {
        String path = registeredName.substring(registeredName.indexOf(':') + 1);
        String type = path.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        return cut(type, MAX_TYPE);
    }

    /**
     * Whether a listed shop stands at a place: then the website has it already (as a player's or
     * the server's shop) and there is nothing to report.
     *
     * @param shops the shops of the shop deals
     * @param place where the shopkeeper stands
     */
    public static boolean isListed(List<ShopDeals.Shop> shops, Position place) {
        return listedShop(shops, place) != null;
    }

    /**
     * The listed shop of a shopkeeper: the first shop of the shop deals within a block (two in height) of it.
     *
     * @param shops the shops of the shop deals
     * @param place where the shopkeeper stands
     * @return the shop, or {@code null} when the shop deals don't list it
     */
    public static ShopDeals.@Nullable Shop listedShop(List<ShopDeals.Shop> shops, Position place) {
        for (ShopDeals.Shop shop : shops) {
            Position other = shop.place();
            if (other.world().equals(place.world())
                    && Math.abs(Math.floor(other.x()) - Math.floor(place.x())) <= SAME_PLACE_XZ
                    && Math.abs(Math.floor(other.z()) - Math.floor(place.z())) <= SAME_PLACE_XZ
                    && Math.abs(Math.floor(other.y()) - Math.floor(place.y())) <= SAME_PLACE_Y) {
                return shop;
            }
        }
        return null;
    }

    private List<Trade> sent() {
        return trades.stream()
                .filter(trade -> !trade.costs().isEmpty())
                .limit(MAX_TRADES)
                .toList();
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    private static int bytes(JsonObject json) {
        return json.toString().getBytes(StandardCharsets.UTF_8).length;
    }
}
