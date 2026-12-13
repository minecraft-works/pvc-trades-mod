package com.minecraftworks.pvctrades;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

/**
 * The web repository's generated contracts ({@code docs/contracts}, ADR-051 there), copied to the test resources:
 * JSON Schemas (draft 2020-12), {@code constants.json} and the route vectors.
 */
public final class Contracts {
    private static final SchemaRegistry REGISTRY =
            SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
    private static final Map<String, Schema> SCHEMAS = new ConcurrentHashMap<>();

    private Contracts() {}

    /** A file of the contracts folder as text. */
    public static String text(String file) {
        try (InputStream in = Contracts.class.getResourceAsStream("/contracts/" + file)) {
            if (in == null) {
                throw new IllegalArgumentException("No contract file " + file);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** {@code constants.json}: the numbers both programs use, under their names in the web's code. */
    public static JsonObject constants() {
        return JsonParser.parseString(text("constants.json")).getAsJsonObject();
    }

    /** A route vector file: one vector per element. */
    public static JsonArray vectors(String file) {
        return JsonParser.parseString(text(file)).getAsJsonArray();
    }

    /**
     * What a schema finds wrong with a JSON value; empty when it is valid.
     *
     * @param schema the schema's name without {@code .schema.json}, e.g. {@code sync-client-message}
     */
    public static List<String> errors(String schema, JsonElement json) {
        Schema compiled = SCHEMAS.computeIfAbsent(schema, name -> REGISTRY.getSchema(text(name + ".schema.json")));
        return compiled.validate(json.toString(), InputFormat.JSON).stream()
                .map(error -> error.getInstanceLocation() + " " + error.getMessage())
                .toList();
    }

    /** Fails when the value does not follow the schema. */
    public static void assertValid(String schema, JsonElement json) {
        assertEquals(List.of(), errors(schema, json), () -> "Not a valid " + schema + ": " + json);
    }

    /** Fails when the WebSocket message does not follow {@code sync-client-message}. */
    public static void assertValidClientMessage(String message) {
        assertValid("sync-client-message", JsonParser.parseString(message));
    }
}
