package com.minecraftworks.pvctrades.ratchet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.ratchet.JavaSource.Measured;
import com.minecraftworks.pvctrades.ratchet.JavaSource.MethodSize;
import com.minecraftworks.pvctrades.ratchet.SizeRatchet.Baseline;
import com.minecraftworks.pvctrades.ratchet.SizeRatchet.Offender;

class SizeRatchetTest {
    private static final String FILE = "src/main/java/A.java";

    private static Baseline baseline(String json) {
        return Baseline.fromJson(JsonParser.parseString(json));
    }

    @Test
    void findsFilesAndMethodsOverTheirLimits() {
        Measured measured =
                new Measured(401, List.of(new MethodSize("A.small", 3, 75), new MethodSize("A.big", 90, 76)), false);
        assertEquals(
                List.of(new Offender(FILE, null, 1, 401, 400), new Offender(FILE, "A.big", 90, 76, 75)),
                SizeRatchet.offenders(Map.of(FILE, measured)));
    }

    @Test
    void anOffenderMustBeListedWithItsSize() {
        Baseline listed = baseline("{\"files\":{\"" + FILE + "\":420},\"methods\":{\"" + FILE + "\":{\"A.big\":80}}}");
        assertEquals(
                List.of(),
                SizeRatchet.problems(
                        List.of(new Offender(FILE, null, 1, 420, 400), new Offender(FILE, "A.big", 9, 80, 75)),
                        listed));

        List<String> problems = SizeRatchet.problems(
                List.of(
                        new Offender(FILE, null, 1, 421, 400),
                        new Offender(FILE, "A.big", 9, 79, 75),
                        new Offender(FILE, "A.other", 30, 76, 75)),
                listed);
        assertEquals(3, problems.size(), problems::toString);
        assertTrue(problems.get(0).contains("grown from 420"), problems.get(0));
        assertTrue(problems.get(1).contains("down from 80"), problems.get(1));
        assertTrue(problems.get(2).startsWith(FILE + ":30 method A.other: 76 lines, over the limit"), problems.get(2));
    }

    @Test
    void anEntryNoLongerNeededFails() {
        Baseline listed = baseline("{\"files\":{\"" + FILE + "\":420},\"methods\":{\"" + FILE + "\":{\"A.big\":80}}}");
        List<String> problems = SizeRatchet.problems(List.of(new Offender(FILE, "A.big", 9, 80, 75)), listed);
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(problems.get(0).startsWith(FILE + " file: in "), problems.get(0));
    }

    @Test
    void shrinkingLowersAndDropsEntriesButNeverAddsOrRaises() {
        Baseline listed = baseline(
                "{\"files\":{\"" + FILE + "\":420},\"methods\":{\"" + FILE + "\":{\"A.big\":80,\"A.grown\":76}}}");
        Baseline shrunk = SizeRatchet.shrink(
                List.of(
                        new Offender(FILE, "A.big", 9, 78, 75),
                        new Offender(FILE, "A.grown", 20, 90, 75),
                        new Offender(FILE, "A.new", 40, 76, 75)),
                listed);
        assertEquals(Map.of(), shrunk.files());
        assertEquals(Map.of(FILE, Map.of("A.big", 78, "A.grown", 76)), shrunk.methods());
    }
}
