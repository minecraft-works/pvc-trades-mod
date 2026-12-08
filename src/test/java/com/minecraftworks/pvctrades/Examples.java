package com.minecraftworks.pvctrades;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** The protocol examples of the web app's docs/sync-protocol/examples, copied to the test resources. */
public final class Examples {
    private Examples() {
    }

    public static String text(String name) {
        try (InputStream in = Examples.class.getResourceAsStream("/sync-protocol/examples/" + name + ".json")) {
            if (in == null) {
                throw new IllegalArgumentException("No example " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonObject json(String name) {
        return JsonParser.parseString(text(name)).getAsJsonObject();
    }
}
