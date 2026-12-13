package com.minecraftworks.pvctrades.sync;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

/**
 * One entry of the account: a value in a collection, or its deletion.
 *
 * @param c collection, e.g. {@code cart}
 * @param k key within the collection
 * @param v value; {@code null} deletes the entry
 */
public record Entry(String c, String k, @Nullable JsonElement v) {

    /** Reads an entry; a missing or JSON {@code null} value is a deletion. */
    public static Entry fromJson(JsonObject json) {
        JsonElement value = json.get("v");
        return new Entry(
                json.get("c").getAsString(),
                json.get("k").getAsString(),
                value == null || value instanceof JsonNull ? null : value);
    }

    /** Reads an entry as {@link #fromJson}, {@code null} when its collection or key is not a string. */
    public static @Nullable Entry read(JsonObject json) {
        return isString(json.get("c")) && isString(json.get("k")) ? fromJson(json) : null;
    }

    private static boolean isString(@Nullable JsonElement value) {
        return value != null
                && value.isJsonPrimitive()
                && value.getAsJsonPrimitive().isString();
    }

    public boolean isDeletion() {
        return v == null;
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("c", c);
        json.addProperty("k", k);
        if (v != null) {
            json.add("v", v);
        }
        return json;
    }
}
