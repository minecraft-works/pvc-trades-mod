package com.minecraftworks.pvctrades;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

/**
 * The last game test (listed last in fabric.mod.json): fails the run with every game test that failed before it, or
 * writes {@link #PASSED} in the game directory. Fabric stops at the first test that throws; {@link GameTestWorld#run}
 * records a failure here instead, so the tests after it still run and one run shows every failure. The game can also
 * shut down in the middle of a test and still exit with 0: the build checks the file, which only a run that got here
 * with no failure writes.
 */
@SuppressWarnings("UnstableApiUsage")
public final class GameTestResults implements FabricClientGameTest {
    /** The file in the game directory that says every game test ran and passed (checked by build.gradle). */
    static final String PASSED = "pvctrades-gametest-passed.txt";

    private static final Logger LOG = LoggerFactory.getLogger("pvctrades-gametest");
    /** Only used on the test thread. */
    private static final List<String> PASSES = new ArrayList<>();
    /** Only used on the test thread. */
    private static final List<Failure> FAILURES = new ArrayList<>();

    private record Failure(String test, Throwable error) {}

    /** A test passed. */
    static void passed(String test) {
        LOG.info("Game test {} passed", test);
        PASSES.add(test);
    }

    /** Keeps a test's failure for the end of the run. */
    static void failed(String test, Throwable error) {
        LOG.error("Game test {} failed", test, error);
        FAILURES.add(new Failure(test, error));
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (FAILURES.isEmpty()) {
            try {
                Files.write(FabricLoader.getInstance().getGameDir().resolve(PASSED), PASSES, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException("Could not write " + PASSED, e);
            }
            LOG.info("Every game test passed: {}", String.join(", ", PASSES));
            return;
        }
        AssertionError failed = new AssertionError("Game tests failed: "
                + String.join(", ", FAILURES.stream().map(Failure::test).toList()));
        for (Failure failure : FAILURES) {
            failed.addSuppressed(failure.error());
        }
        throw failed;
    }
}
