package com.minecraftworks.pvctrades.ratchet;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/**
 * The checkout the ratchets look at: {@value #PROJECT_DIR} (set by {@code gradlew ratchets}, else the working
 * directory), its sources and its baselines in {@code ratchets/}.
 */
final class Project {
    /** The system property naming the project's folder. */
    static final String PROJECT_DIR = "pvctrades.projectDir";

    /** The system property that makes the ratchets rewrite their baselines, smaller only. */
    static final String SHRINK = "pvctrades.shrinkBaselines";

    static final String MAIN = "src/main/java";
    static final String TEST = "src/test/java";

    /** How to update a baseline, for the messages. */
    static final String SHRINK_COMMAND = "gradlew ratchets -PshrinkBaselines";

    private static final Gson GSON =
            new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private Project() {}

    static Path root() {
        return Path.of(System.getProperty(PROJECT_DIR, "")).toAbsolutePath();
    }

    static boolean shrinking() {
        return Boolean.getBoolean(SHRINK);
    }

    /** Every {@code .java} file under a folder of the project, by its path from the project with {@code /}. */
    static Map<String, String> javaFiles(String folder) {
        Path root = root();
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(root.resolve(folder))) {
            for (Path path : paths.filter(p -> p.toString().endsWith(".java")).toList()) {
                String relative = root.relativize(path).toString().replace('\\', '/');
                files.put(relative, Files.readString(path, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }

    static boolean exists(String path) {
        return Files.isRegularFile(root().resolve(path));
    }

    static JsonElement readJson(String path) {
        try {
            return JsonParser.parseString(Files.readString(root().resolve(path), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void writeJson(String path, Object value) {
        try {
            Files.writeString(root().resolve(path), GSON.toJson(value) + "\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
