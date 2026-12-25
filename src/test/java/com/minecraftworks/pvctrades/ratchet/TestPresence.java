package com.minecraftworks.pvctrades.ratchet;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Predicate;

import com.google.gson.JsonElement;

import com.minecraftworks.pvctrades.ratchet.JavaSource.Measured;

/**
 * The test presence ratchet (docs/adr/0002-ratchets.md): every source file of a pure package has a unit test of
 * the same name plus {@code Test} in the same package of {@code src/test/java}. A {@code package-info.java} and a file
 * that declares types and constants only ({@link Measured#typesOnly()}) need none. Today's untested files are
 * listed in {@value #BASELINE}, which may only shrink.
 */
final class TestPresence {
    /** The packages without Minecraft classes, unit tested (AGENTS.md); their sub-packages too. */
    static final List<String> PURE_PACKAGES =
            List.of("sync", "route", "deals", "report", "mapart", "collect", "marker", "visit");

    static final String BASELINE = "ratchets/test-presence-baseline.json";

    private static final String ROOT_PACKAGE = "/com/minecraftworks/pvctrades/";
    private static final String JAVA = ".java";

    private TestPresence() {}

    /** Whether a main source file is in a pure package. */
    static boolean isPure(String path) {
        return PURE_PACKAGES.stream().anyMatch(name -> path.startsWith(Project.MAIN + ROOT_PACKAGE + name + "/"));
    }

    /** The unit test a main source file needs: {@code src/test/java/<same package>/<Name>Test.java}. */
    static String testOf(String path) {
        return Project.TEST + path.substring(Project.MAIN.length(), path.length() - JAVA.length()) + "Test" + JAVA;
    }

    /**
     * The files of the pure packages that need a unit test and have none.
     *
     * @param measured the main source files by path
     * @param exists whether a test file exists, by path
     */
    static SortedSet<String> untested(Map<String, Measured> measured, Predicate<String> exists) {
        SortedSet<String> untested = new TreeSet<>();
        for (Map.Entry<String, Measured> file : measured.entrySet()) {
            String path = file.getKey();
            if (isPure(path)
                    && !path.endsWith("/package-info.java")
                    && !file.getValue().typesOnly()
                    && !exists.test(testOf(path))) {
                untested.add(path);
            }
        }
        return untested;
    }

    /** New untested files (not listed) and listed ones that have a test now, hold types only or are gone. */
    static List<String> problems(SortedSet<String> untested, SortedSet<String> baseline) {
        List<String> problems = new ArrayList<>();
        for (String path : untested) {
            if (!baseline.contains(path)) {
                problems.add(path + ": no unit test, add " + testOf(path));
            }
        }
        for (String path : baseline) {
            if (!untested.contains(path)) {
                problems.add(path + ": in " + BASELINE + " but has a test now, holds types only, was renamed or"
                        + " removed: run " + Project.SHRINK_COMMAND + " (move the entry by hand when renamed)");
            }
        }
        return problems;
    }

    /** The baseline shrunk to the files still untested; nothing added. */
    static SortedSet<String> shrink(SortedSet<String> untested, SortedSet<String> baseline) {
        SortedSet<String> shrunk = new TreeSet<>(baseline);
        shrunk.retainAll(untested);
        return shrunk;
    }

    static SortedSet<String> fromJson(JsonElement json) {
        SortedSet<String> baseline = new TreeSet<>();
        for (JsonElement path : json.getAsJsonObject().getAsJsonArray("untested")) {
            baseline.add(path.getAsString());
        }
        return baseline;
    }

    static Map<String, Object> toJson(SortedSet<String> baseline) {
        return Map.of("untested", baseline);
    }
}
