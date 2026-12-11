package com.minecraftworks.pvctrades.mapart;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.route.Position;

/**
 * What a picture shows: an item a listed shop sells, a filled map or a map in a bundle.
 *
 * @param x the shop's place as the shop deals give it
 * @param y the shop's place
 * @param z the shop's place
 * @param world {@code overworld}, {@code the_nether} or {@code the_end}
 * @param type {@link #FILLED_MAP} or a bundle of any colour ({@code BUNDLE}, {@code RED_BUNDLE}), as the feed writes it
 * @param name the item's custom name as the feed writes it, empty for none
 * @param part a bundle's slot, 0 first; {@code null} for a filled map
 * @param parts how many maps the bundle holds; {@code null} for a filled map
 * @param source how the link was made
 */
public record Link(
        int x,
        int y,
        int z,
        String world,
        String type,
        String name,
        @Nullable Integer part,
        @Nullable Integer parts,
        Source source) {
    public static final String FILLED_MAP = "FILLED_MAP";
    public static final String BUNDLE = "BUNDLE";
    /** The feed's types of bundles, of every colour: {@code BUNDLE}, {@code RED_BUNDLE}, {@code LIGHT_BLUE_BUNDLE}. */
    private static final Pattern BUNDLE_TYPE = Pattern.compile("(?:[A-Z]+_)*BUNDLE");
    /** Most maps in a bundle the protocol takes. */
    public static final int MAX_PARTS = 64;

    /** How a picture got its link: the order is how sure it is. */
    public enum Source {
        /** Its custom name equals a filled map a listed shop nearby sells. */
        NAME,
        /** The player chose it. */
        HAND,
        /** A listed shop's trade window offered it: exact. */
        TRADE
    }

    /** A filled map a shop sells. */
    public static Link map(Position shop, String name, Source source) {
        return new Link(
                block(shop.x()), block(shop.y()), block(shop.z()), shop.world(), FILLED_MAP, name, null, null, source);
    }

    /**
     * A map in a bundle a shop sells; without {@code part} and {@code parts} while the slot is unknown.
     *
     * @param type the bundle's type as the feed writes it: {@code BUNDLE}, {@code RED_BUNDLE}…
     */
    public static Link bundle(
            Position shop, String type, String name, @Nullable Integer part, @Nullable Integer parts, Source source) {
        return new Link(
                block(shop.x()), block(shop.y()), block(shop.z()), shop.world(), type, name, part, parts, source);
    }

    /** Whether the feed's type is a bundle, of any colour. */
    public static boolean isBundleType(@Nullable String type) {
        return type != null && BUNDLE_TYPE.matcher(type).matches();
    }

    /** e.g. "Bundle", "Red bundle", "Light blue bundle" */
    public static String bundleName(String type) {
        String words = type.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    public Position place() {
        return new Position(x, y, z, world);
    }

    public boolean isBundle() {
        return isBundleType(type);
    }

    /** The same item of the same shop (and the same slot), however it was linked. */
    public boolean sameItem(Link other) {
        return x == other.x
                && y == other.y
                && z == other.z
                && world.equals(other.world)
                && type.equals(other.type)
                && name.equals(other.name)
                && Objects.equals(part, other.part);
    }

    /** Whether it sells at that place. */
    public boolean isAt(Position shop) {
        return x == block(shop.x()) && y == block(shop.y()) && z == block(shop.z()) && world.equals(shop.world());
    }

    /** e.g. "Shelf", "Unnamed map", "Red bundle “Garden”, map 2 of 4" */
    public String describeItem() {
        if (!isBundle()) {
            return name.isEmpty() ? "Unnamed map" : name;
        }
        String bundle = bundleName(type) + (name.isEmpty() ? "" : " “" + name + "”");
        Integer slot = part;
        Integer count = parts;
        if (slot == null) {
            return bundle;
        }
        return bundle + ", map " + (slot + 1) + (count == null ? "" : " of " + count);
    }

    JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("x", x);
        json.addProperty("y", y);
        json.addProperty("z", z);
        json.addProperty("world", world);
        json.addProperty("type", type);
        json.addProperty("name", name);
        if (part != null) {
            json.addProperty("part", part);
        }
        if (parts != null) {
            json.addProperty("parts", parts);
        }
        json.addProperty("source", source.name());
        return json;
    }

    static @Nullable Link fromJson(@Nullable JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        try {
            JsonObject json = element.getAsJsonObject();
            return new Link(
                    json.get("x").getAsInt(),
                    json.get("y").getAsInt(),
                    json.get("z").getAsInt(),
                    json.get("world").getAsString(),
                    json.get("type").getAsString(),
                    json.get("name").getAsString(),
                    json.has("part") ? json.get("part").getAsInt() : null,
                    json.has("parts") ? json.get("parts").getAsInt() : null,
                    Source.valueOf(json.get("source").getAsString()));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int block(double coordinate) {
        return (int) Math.floor(coordinate);
    }
}
