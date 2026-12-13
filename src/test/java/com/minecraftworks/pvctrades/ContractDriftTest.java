package com.minecraftworks.pvctrades;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * The mod's copies of the web repository's contract examples are the same JSON as the web's (objects compared
 * without their keys' order). Runs when {@value #WEB_DOCS} names the web repository's {@code docs} folder ({@code
 * gradlew build -PwebDocs=<dir>}; CI checks it out at the commit in {@code contract.ref}), skipped otherwise.
 */
class ContractDriftTest {
    /** The system property naming the web repository's {@code docs} folder. */
    static final String WEB_DOCS = "pvctrades.webDocs";

    /** Folders of {@code docs} copied to the test resources with the same layout: every JSON file in them is compared. */
    static final List<String> FOLDERS = List.of("sync-protocol/examples", "shop-deals", "map-art", "contracts");

    /** Web examples the mod deliberately has no copy of, as paths relative to {@code docs}. */
    static final Set<String> NOT_COPIED = Set.of();

    @TestFactory
    Stream<DynamicTest> everyWebExampleHasAnEqualCopy() {
        Path web = webDocs();
        List<DynamicTest> tests = new ArrayList<>();
        for (String example : jsonFiles(web)) {
            if (NOT_COPIED.contains(example)) {
                continue;
            }
            tests.add(DynamicTest.dynamicTest(example, () -> {
                Path copy = modResources().resolve(example);
                assertTrue(Files.isRegularFile(copy), "The mod has no copy of docs/" + example);
                assertEquals(canonical(web.resolve(example)), canonical(copy), "docs/" + example + " changed");
            }));
        }
        return tests.stream();
    }

    @Test
    void everyCopyHasAWebExample() {
        Set<String> extra = jsonFiles(modResources());
        extra.removeAll(jsonFiles(webDocs()));
        assertEquals(Set.of(), extra, "Copies of examples the web repository no longer has");
    }

    @Test
    void comparesObjectsWithoutTheirKeysOrder() {
        assertEquals(
                canonical(JsonParser.parseString("{\"b\":[1.0,{\"d\":0.0,\"c\":\"x\"}],\"a\":null}")),
                canonical(JsonParser.parseString("{\"a\":null,\"b\":[1,{\"c\":\"x\",\"d\":0}]}")));
        assertNotEquals(canonical(JsonParser.parseString("[1,2]")), canonical(JsonParser.parseString("[2,1]")));
    }

    private static Path webDocs() {
        String folder = System.getProperty(WEB_DOCS, "");
        assumeTrue(!folder.isBlank(), "No " + WEB_DOCS + ": run with -PwebDocs=<the web repository's docs>");
        Path web = Path.of(folder);
        assertTrue(Files.isDirectory(web), WEB_DOCS + " is not a folder: " + web);
        return web;
    }

    private static Path modResources() {
        String folder = FOLDERS.getFirst();
        URL url = ContractDriftTest.class.getResource("/" + folder);
        if (url == null) {
            throw new IllegalStateException("No test resources " + folder);
        }
        try {
            Path root = Path.of(url.toURI());
            for (int depth = folder.split("/").length; depth > 0; depth--) {
                root = root.getParent();
            }
            return root;
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The JSON files in {@link #FOLDERS} under a root, as paths relative to it with forward slashes. */
    private static Set<String> jsonFiles(Path root) {
        Set<String> files = new TreeSet<>();
        for (String folder : FOLDERS) {
            Path dir = root.resolve(folder);
            if (!Files.isDirectory(dir)) {
                continue;
            }
            try (Stream<Path> walk = Files.walk(dir)) {
                walk.filter(path -> Files.isRegularFile(path)
                                && path.getFileName().toString().endsWith(".json"))
                        .map(path -> root.relativize(path)
                                .toString()
                                .replace(path.getFileSystem().getSeparator(), "/"))
                        .forEach(files::add);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return files;
    }

    private static String canonical(Path file) throws IOException {
        return canonical(JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)))
                .toString();
    }

    /** The same JSON with the keys of every object sorted and every number in one form. */
    static JsonElement canonical(JsonElement json) {
        if (json.isJsonObject()) {
            Map<String, JsonElement> sorted = new TreeMap<>();
            for (Map.Entry<String, JsonElement> field : json.getAsJsonObject().entrySet()) {
                sorted.put(field.getKey(), canonical(field.getValue()));
            }
            JsonObject object = new JsonObject();
            sorted.forEach(object::add);
            return object;
        }
        if (json.isJsonArray()) {
            JsonArray array = new JsonArray();
            for (JsonElement item : json.getAsJsonArray()) {
                array.add(canonical(item));
            }
            return array;
        }
        if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isNumber()) {
            BigDecimal number = json.getAsBigDecimal().stripTrailingZeros();
            // A whole number as a BigInteger, so the message shows 1796735000000, not 1.796735E+12
            return new JsonPrimitive(number.scale() <= 0 ? number.toBigIntegerExact() : number);
        }
        return json;
    }
}
