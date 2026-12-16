package com.minecraftworks.pvctrades.ratchet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.minecraftworks.pvctrades.ratchet.JavaSource.Measured;
import com.minecraftworks.pvctrades.ratchet.JavaSource.MethodSize;

class JavaSourceTest {
    private static Measured measure(String... lines) {
        Measured measured = JavaSource.measure(Map.of("A.java", String.join("\n", lines) + "\n"))
                .get("A.java");
        assertTrue(measured != null);
        return measured;
    }

    @Test
    void blankAndCommentLinesDoNotCount() {
        assertArrayEquals(
                new boolean[] {false, false, true, false, false, true, true, false, true}, JavaSource.codeLines("""
                        /** Javadoc
                         * more */
                        int a = 1; // trailing comment

                        // a line comment
                        /* before */ int b;
                        String s = "// not a comment";
                        /* a block comment */
                        char c = '"'; /* " */
                        """));
    }

    @Test
    void textBlocksAreCodeExceptTheirBlankLines() {
        assertArrayEquals(
                new boolean[] {true, true, false, true, true, true},
                JavaSource.codeLines(String.join(
                        "\n", "String s = \"\"\"", "    /* text */", "", "    line \\", "    \"\"\";", "int x;")));
    }

    @Test
    void measuresMethodsFromTheirFirstToTheirLastLine() {
        Measured measured = measure(
                "class A {",
                "    /** Javadoc does not count. */",
                "    @Deprecated",
                "    void run() {",
                "        // nor do comments",
                "",
                "        int x = 1;",
                "    }",
                "    A() {}",
                "    void run(int x) {}",
                "    abstract static class B {",
                "        abstract void skip();",
                "        Object make() {",
                "            return new Runnable() {",
                "                public void run() {}",
                "            };",
                "        }",
                "    }",
                "}");
        assertEquals(16, measured.lines());
        assertEquals(
                List.of(
                        new MethodSize("A.run", 3, 4),
                        new MethodSize("A.constructor", 9, 1),
                        new MethodSize("A.run #2", 10, 1),
                        new MethodSize("A.B.make", 13, 5),
                        new MethodSize("A.B.make > <anonymous>.run", 15, 1)),
                measured.methods());
    }

    @Test
    void typesAndConstantsOnlyNeedNoTest() {
        assertTrue(measure("record A(int x) {", "    static final int MAX = 3;", "}")
                .typesOnly());
        assertTrue(measure("interface A {", "    int x();", "    enum B { C, D }", "}")
                .typesOnly());
        assertFalse(measure("record A(int x) {", "    A {", "    }", "}").typesOnly());
        assertFalse(measure("interface A {", "    default int x() { return 1; }", "}")
                .typesOnly());
        assertFalse(measure("class A {", "    static {", "    }", "}").typesOnly());
        assertFalse(measure("class A {", "    Runnable r = () -> {};", "}").typesOnly());
        assertFalse(measure("class A {", "    Runnable r = A::new;", "}").typesOnly());
    }

    @Test
    void failsOnWhatJavacCannotParse() {
        assertThrows(IllegalArgumentException.class, () -> measure("class A {"));
    }
}
