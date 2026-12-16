package com.minecraftworks.pvctrades.ratchet;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.Map;
import java.util.SortedSet;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.ratchet.JavaSource.Measured;
import com.minecraftworks.pvctrades.ratchet.SizeRatchet.Baseline;
import com.minecraftworks.pvctrades.ratchet.SizeRatchet.Offender;

/**
 * The ratchets on this checkout's {@code src/main/java} (docs/adr/0002-ratchets.md); {@code gradlew ratchets
 * -PshrinkBaselines} first rewrites the baselines without what is fixed.
 */
class RatchetsTest {
    private static Map<String, Measured> main = Map.of();

    @BeforeAll
    static void measure() {
        main = JavaSource.measure(Project.javaFiles(Project.MAIN));
    }

    @Test
    void filesAndMethodsKeepWithinTheirSizes() {
        List<Offender> offenders = SizeRatchet.offenders(main);
        Baseline baseline = Baseline.fromJson(Project.readJson(SizeRatchet.BASELINE));
        if (Project.shrinking()) {
            baseline = SizeRatchet.shrink(offenders, baseline);
            Project.writeJson(SizeRatchet.BASELINE, baseline.toJson());
        }
        assertNoProblems(SizeRatchet.problems(offenders, baseline));
    }

    @Test
    void pureFilesHaveUnitTests() {
        SortedSet<String> untested = TestPresence.untested(main, Project::exists);
        SortedSet<String> baseline = TestPresence.fromJson(Project.readJson(TestPresence.BASELINE));
        if (Project.shrinking()) {
            baseline = TestPresence.shrink(untested, baseline);
            Project.writeJson(TestPresence.BASELINE, TestPresence.toJson(baseline));
        }
        assertNoProblems(TestPresence.problems(untested, baseline));
    }

    @Test
    void measuresEveryMainSourceFile() {
        assertTrue(main.size() > 50, "Not the mod's sources: " + main.size() + " files in " + Project.root());
    }

    private static void assertNoProblems(List<String> problems) {
        if (!problems.isEmpty()) {
            fail("\n" + String.join("\n", problems));
        }
    }
}
