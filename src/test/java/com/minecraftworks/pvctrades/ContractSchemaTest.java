package com.minecraftworks.pvctrades;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * Every example of the web repository's docs follows its JSON Schema (docs/contracts), except those that show what a
 * newer device or server may send: a reader ignores them (or a server refuses them), so they must not pass the schema
 * of this protocol version.
 */
class ContractSchemaTest {
    private static final String CLIENT = "sync-client-message";
    private static final String SERVER = "sync-server-message";

    /** The examples of docs/sync-protocol/examples and the schema each follows. */
    private static final Map<String, String> EXAMPLES = Map.ofEntries(
            Map.entry("client-hello", CLIENT),
            Map.entry("client-ops", CLIENT),
            Map.entry("client-ping", CLIENT),
            Map.entry("client-presence", CLIENT),
            // A field this version doesn't know: objects allow it, the server reads the message without it
            Map.entry("client-unknown-field", CLIENT),
            Map.entry("server-ack", SERVER),
            Map.entry("server-changes", SERVER),
            Map.entry("server-error", SERVER),
            Map.entry("server-pong", SERVER),
            Map.entry("server-presence", SERVER),
            Map.entry("server-revoked", SERVER),
            Map.entry("server-watchers", SERVER),
            Map.entry("server-welcome", SERVER),
            Map.entry("server-unknown-field", SERVER),
            // A collection this version doesn't know: the server's messages read any, a client skips its entries
            Map.entry("server-changes-unknown-collection", SERVER),
            Map.entry("server-welcome-unknown-collection", SERVER),
            Map.entry("http-credentials", "sync-device-credentials"),
            Map.entry("http-devices", "sync-device-list"),
            Map.entry("http-register", "sync-device-registration"),
            Map.entry("http-pairing-code", "sync-pairing-code"),
            Map.entry("http-map-art", "map-art-report"),
            Map.entry("http-map-art-unlinked", "map-art-report"),
            Map.entry("http-map-art-piece", "map-art-piece"),
            Map.entry("http-map-art-seen", "map-art-seen"),
            Map.entry("http-map-art-bundles", "map-art-bundles"),
            Map.entry("http-shop", "reported-shop"));

    /**
     * Examples of the presence extras (travel, speed, look, gone) whose schemas are not copied yet: the copies in
     * {@code contracts/} predate them. Each is checked once its schema knows the field named here; when the web's
     * regenerated schemas are copied, move these to {@link #EXAMPLES}.
     */
    private static final Map<String, Pending> PENDING = Map.of(
            "client-presence-travel", new Pending(CLIENT, "travel"),
            "client-presence-gone", new Pending(CLIENT, "gone"),
            "server-presence-travel", new Pending(SERVER, "travel"),
            "server-presence-gone", new Pending(SERVER, "gone"));

    private record Pending(String schema, String field) {}

    /** Examples of a newer device or server, which this version's schema refuses. */
    private static final Map<String, String> NEWER = Map.of(
            "client-unknown-type", CLIENT,
            // ops only take the collections the server knows
            "client-ops-unknown-collection", CLIENT,
            "client-hello-unsupported-version", CLIENT,
            "server-unknown-type", SERVER);

    /** The value examples ({@code { c, k, v }}) and the schema of their value. */
    private static final Map<String, String> VALUES = Map.of(
            "value-cart", "sync-value-cart",
            "value-hidden-owner", "sync-value-hidden",
            "value-hidden-shop", "sync-value-hidden",
            "value-prefs-flip-alerts", "sync-value-prefs-flip-alerts",
            "value-prefs-player", "sync-value-prefs-player",
            "value-progress", "sync-value-progress",
            "value-route", "sync-value-route",
            "value-watchlist", "sync-value-watchlist");

    /** The documents outside the protocol's examples, as paths of the test resources, and their schemas. */
    private static final Map<String, String> DOCUMENTS = Map.of(
            "shop-deals/example.json", "shop-deals",
            "map-art/example-index.json", "map-art-index");

    /** Schemas of what the mod neither sends nor reads. */
    private static final Set<String> UNUSED = Set.of("map-art-groups");

    @TestFactory
    Stream<DynamicTest> everyExampleFollowsItsSchema() {
        List<DynamicTest> tests = new ArrayList<>();
        EXAMPLES.forEach((example, schema) -> tests.add(
                DynamicTest.dynamicTest(example, () -> Contracts.assertValid(schema, Examples.json(example)))));
        VALUES.forEach((example, schema) -> tests.add(DynamicTest.dynamicTest(example, () -> {
            JsonObject entry = Examples.json(example);
            Contracts.assertValid(schema, entry.get("v"));
            Contracts.assertValid(CLIENT, ops(entry));
        })));
        DOCUMENTS.forEach((document, schema) -> tests.add(DynamicTest.dynamicTest(
                document, () -> Contracts.assertValid(schema, JsonParser.parseString(resource(document))))));
        return tests.stream();
    }

    @TestFactory
    Stream<DynamicTest> pendingExamplesFollowTheirSchemaOnceItKnowsThem() {
        return PENDING.entrySet().stream()
                .map(example -> DynamicTest.dynamicTest(example.getKey(), () -> {
                    Pending pending = example.getValue();
                    assumeTrue(
                            Contracts.text(pending.schema() + ".schema.json").contains('"' + pending.field() + '"'),
                            pending.schema() + " is not copied with " + pending.field() + " yet");
                    Contracts.assertValid(pending.schema(), Examples.json(example.getKey()));
                }));
    }

    @TestFactory
    Stream<DynamicTest> examplesOfANewerVersionFailTheSchema() {
        return NEWER.entrySet().stream()
                .map(example -> DynamicTest.dynamicTest(
                        example.getKey(),
                        () -> assertFalse(
                                Contracts.errors(example.getValue(), Examples.json(example.getKey()))
                                        .isEmpty(),
                                example.getKey() + " passes " + example.getValue())));
    }

    @Test
    void everyExampleAndSchemaIsChecked() {
        Set<String> examples = new TreeSet<>();
        examples.addAll(EXAMPLES.keySet());
        examples.addAll(NEWER.keySet());
        examples.addAll(VALUES.keySet());
        examples.addAll(PENDING.keySet());
        assertEquals(examples, names(folder("sync-protocol/examples"), ".json"), "examples without a schema here");

        Set<String> schemas = new TreeSet<>(UNUSED);
        schemas.addAll(EXAMPLES.values());
        schemas.addAll(VALUES.values());
        schemas.addAll(DOCUMENTS.values());
        assertEquals(names(folder("contracts"), ".schema.json"), schemas, "schemas no example is checked against");
    }

    @Test
    void theSchemasRefuseWhatTheyShould() {
        JsonObject presence = Examples.json("client-presence");
        presence.addProperty("player", "A".repeat(17));
        assertFalse(Contracts.errors(CLIENT, presence).isEmpty());
        JsonObject ops = Examples.json("client-ops");
        ops.getAsJsonArray("ops").get(0).getAsJsonObject().addProperty("c", "notes");
        assertFalse(Contracts.errors(CLIENT, ops).isEmpty(), "a collection this version doesn't know");
    }

    /** A client {@code ops} message carrying one entry. */
    private static JsonObject ops(JsonObject entry) {
        JsonObject message = new JsonObject();
        message.addProperty("type", "ops");
        message.addProperty("id", 1);
        JsonArray list = new JsonArray();
        list.add(entry);
        message.add("ops", list);
        return message;
    }

    private static String resource(String path) {
        try (InputStream in = ContractSchemaTest.class.getResourceAsStream("/" + path)) {
            if (in == null) {
                throw new IllegalArgumentException("No test resource " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Path folder(String path) {
        URL url = ContractSchemaTest.class.getResource("/" + path);
        if (url == null) {
            throw new IllegalArgumentException("No test resources " + path);
        }
        try {
            return Path.of(url.toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The names of the files in a folder that end in a suffix, without it. */
    private static Set<String> names(Path folder, String suffix) {
        try (Stream<Path> files = Files.list(folder)) {
            Set<String> names = new TreeSet<>();
            files.map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(suffix))
                    .map(name -> name.substring(0, name.length() - suffix.length()))
                    .forEach(names::add);
            return names;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
