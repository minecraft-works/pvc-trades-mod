package com.minecraftworks.pvctrades.ratchet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.ratchet.JavaSource.Measured;

class TestPresenceTest {
    private static final String ROUTE = "src/main/java/com/minecraftworks/pvctrades/route/";
    private static final Measured CODE = new Measured(10, List.of(), false);
    private static final Measured TYPES = new Measured(3, List.of(), true);

    private static SortedSet<String> set(String... paths) {
        return new TreeSet<>(List.of(paths));
    }

    @Test
    void onlyThePurePackagesNeedTests() {
        assertTrue(TestPresence.isPure(ROUTE + "Stop.java"));
        assertTrue(TestPresence.isPure("src/main/java/com/minecraftworks/pvctrades/mapart/MapColors.java"));
        assertFalse(TestPresence.isPure("src/main/java/com/minecraftworks/pvctrades/client/hud/RouteHud.java"));
        assertFalse(TestPresence.isPure("src/main/java/com/minecraftworks/pvctrades/ModConfig.java"));
        assertFalse(TestPresence.isPure("src/main/java/com/minecraftworks/pvctrades/routeextra/Stop.java"));
    }

    @Test
    void aTestIsTheSameNameWithTestInTheSamePackage() {
        assertEquals(
                "src/test/java/com/minecraftworks/pvctrades/route/StopTest.java",
                TestPresence.testOf(ROUTE + "Stop.java"));
    }

    @Test
    void packageInfoAndTypesOnlyFilesNeedNoTest() {
        Map<String, Measured> measured = Map.of(
                ROUTE + "package-info.java",
                TYPES,
                ROUTE + "Types.java",
                TYPES,
                ROUTE + "Tested.java",
                CODE,
                ROUTE + "Untested.java",
                CODE,
                "src/main/java/com/minecraftworks/pvctrades/client/Ui.java",
                CODE);
        Set<String> tests = Set.of("src/test/java/com/minecraftworks/pvctrades/route/TestedTest.java");
        assertEquals(set(ROUTE + "Untested.java"), TestPresence.untested(measured, tests::contains));
    }

    @Test
    void theBaselineListsExactlyTheUntestedFiles() {
        assertEquals(List.of(), TestPresence.problems(set(ROUTE + "A.java"), set(ROUTE + "A.java")));

        List<String> problems = TestPresence.problems(
                set(ROUTE + "A.java", ROUTE + "New.java"), set(ROUTE + "A.java", ROUTE + "Done.java"));
        assertEquals(2, problems.size(), problems::toString);
        assertTrue(problems.get(0).startsWith(ROUTE + "New.java: no unit test"), problems.get(0));
        assertTrue(problems.get(1).startsWith(ROUTE + "Done.java: in "), problems.get(1));
    }

    @Test
    void shrinkingOnlyDropsEntries() {
        assertEquals(
                set(ROUTE + "A.java"),
                TestPresence.shrink(
                        set(ROUTE + "A.java", ROUTE + "New.java"), set(ROUTE + "A.java", ROUTE + "Done.java")));
    }
}
