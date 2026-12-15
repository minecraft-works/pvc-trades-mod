package com.minecraftworks.pvctrades.ratchet;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import org.jspecify.annotations.Nullable;

/**
 * Measures Java sources for the ratchets (docs/adr/0002-ratchets.md), counted like the web's {@code lint:size}: a line
 * counts when it holds code, not when it is blank or holds only comments. Parsed with javac's own parser.
 */
final class JavaSource {
    private static final String TEXT_BLOCK = "\"\"\"";

    private JavaSource() {}

    /** A method's or constructor's size: its first line, and its lines of code from there to its closing brace. */
    record MethodSize(String name, int line, int lines) {}

    /**
     * A source file's size.
     *
     * @param lines its lines of code
     * @param methods every method and constructor with a body, by name: {@code Outer.Inner.method}, {@code
     *     Type.constructor}, {@code Type.method > <anonymous>.run} for a class inside a method, {@code #2} on a
     *     repeated name (an overload)
     * @param typesOnly whether it declares types and constants only: no method, constructor or initializer with a
     *     body, no lambda and no method reference
     */
    record Measured(int lines, List<MethodSize> methods, boolean typesOnly) {}

    /**
     * Measures source files.
     *
     * @param sources the files' text by path
     * @return each file's size, by the same path
     * @throws IllegalArgumentException when javac cannot parse one
     */
    static Map<String, Measured> measure(Map<String, String> sources) {
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<Source> files = sources.entrySet().stream()
                .map(source -> new Source(source.getKey(), source.getValue()))
                .toList();
        // The diagnostic listener also makes javac keep the trees' end positions
        JavacTask task = (JavacTask) ToolProvider.getSystemJavaCompiler()
                .getTask(null, null, diagnostics, List.of("-proc:none"), null, files);
        Iterable<? extends CompilationUnitTree> units;
        try {
            units = task.parse();
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot read the sources", e);
        }
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                throw new IllegalArgumentException(diagnostic.toString());
            }
        }
        SourcePositions positions = Trees.instance(task).getSourcePositions();
        Map<URI, Source> byUri = new HashMap<>();
        for (Source file : files) {
            byUri.put(file.toUri(), file);
        }
        Map<String, Measured> measured = new LinkedHashMap<>();
        for (CompilationUnitTree unit : units) {
            // javac wraps the file objects it was given
            Source source = byUri.get(unit.getSourceFile().toUri());
            if (source == null) {
                throw new IllegalStateException("javac parsed an unknown file " + unit.getSourceFile());
            }
            boolean[] counted = codeLines(source.text);
            Scanner scanner = new Scanner(unit, positions, counted);
            scanner.scan(unit, null);
            measured.put(
                    source.path,
                    new Measured(count(counted, 1, counted.length), List.copyOf(scanner.methods), scanner.typesOnly));
        }
        return measured;
    }

    /**
     * Which lines hold code: anything but blanks and comments ({@code //}, block comments, Javadoc), with string,
     * character and text block literals as code (a blank line in a text block is not).
     *
     * @return one flag per line, the first line at 0
     */
    static boolean[] codeLines(String text) {
        List<Boolean> lines = new ArrayList<>();
        boolean code = false;
        State state = State.CODE;
        int length = text.length();
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            char next = i + 1 < length ? text.charAt(i + 1) : '\0';
            if (c == '\n') {
                lines.add(code);
                code = false;
                state = state == State.LINE_COMMENT ? State.CODE : state;
                continue;
            }
            switch (state) {
                case LINE_COMMENT -> {}
                case BLOCK_COMMENT -> {
                    if (c == '*' && next == '/') {
                        state = State.CODE;
                        i++;
                    }
                }
                case STRING, CHAR, TEXT_BLOCK -> {
                    code |= !Character.isWhitespace(c);
                    if (c == '\\') {
                        // A text block's line ending escape keeps its newline: the next line is counted on its own
                        i += next == '\n' ? 0 : 1;
                    } else if (state == State.TEXT_BLOCK && text.startsWith(TEXT_BLOCK, i)) {
                        state = State.CODE;
                        i += 2;
                    } else if (c == state.quote) {
                        state = State.CODE;
                    }
                }
                case CODE -> {
                    if (c == '/' && (next == '/' || next == '*')) {
                        state = next == '/' ? State.LINE_COMMENT : State.BLOCK_COMMENT;
                        i++;
                    } else if (!Character.isWhitespace(c)) {
                        code = true;
                        if (text.startsWith(TEXT_BLOCK, i)) {
                            state = State.TEXT_BLOCK;
                            i += 2;
                        } else if (c == '"') {
                            state = State.STRING;
                        } else if (c == '\'') {
                            state = State.CHAR;
                        }
                    }
                }
            }
        }
        if (length == 0 || text.charAt(length - 1) != '\n') {
            lines.add(code);
        }
        boolean[] result = new boolean[lines.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = lines.get(i);
        }
        return result;
    }

    /** The lines of code from line {@code first} to {@code last}, 1-based and inclusive. */
    private static int count(boolean[] counted, int first, int last) {
        int lines = 0;
        for (int line = first; line <= last && line <= counted.length; line++) {
            lines += counted[line - 1] ? 1 : 0;
        }
        return lines;
    }

    private enum State {
        CODE('\0'),
        LINE_COMMENT('\0'),
        BLOCK_COMMENT('\0'),
        STRING('"'),
        CHAR('\''),
        TEXT_BLOCK('\0');

        final char quote;

        State(char quote) {
            this.quote = quote;
        }
    }

    private static final class Source extends SimpleJavaFileObject {
        final String path;
        final String text;

        Source(String path, String text) {
            super(URI.create("string:///" + path.replace('\\', '/')), Kind.SOURCE);
            this.path = path;
            this.text = text;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return text;
        }
    }

    private static final class Scanner extends TreeScanner<@Nullable Void, @Nullable Void> {
        final List<MethodSize> methods = new ArrayList<>();
        boolean typesOnly = true;

        private final CompilationUnitTree unit;
        private final SourcePositions positions;
        private final boolean[] counted;
        private final Map<String, Integer> seen = new HashMap<>();
        private @Nullable String owner;
        private @Nullable String method;

        Scanner(CompilationUnitTree unit, SourcePositions positions, boolean[] counted) {
            this.unit = unit;
            this.positions = positions;
            this.counted = counted;
        }

        @Override
        public @Nullable Void visitClass(ClassTree tree, @Nullable Void unused) {
            String simple = tree.getSimpleName().isEmpty()
                    ? "<anonymous>"
                    : tree.getSimpleName().toString();
            String outer = owner;
            String enclosing = method;
            owner = enclosing != null ? enclosing + " > " + simple : outer != null ? outer + "." + simple : simple;
            method = null;
            for (Tree member : tree.getMembers()) {
                typesOnly &= !(member instanceof BlockTree);
            }
            super.visitClass(tree, null);
            owner = outer;
            method = enclosing;
            return null;
        }

        @Override
        public @Nullable Void visitMethod(MethodTree tree, @Nullable Void unused) {
            if (tree.getBody() == null) {
                return super.visitMethod(tree, null);
            }
            typesOnly = false;
            String own = tree.getName().contentEquals("<init>")
                    ? "constructor"
                    : tree.getName().toString();
            String base = owner + "." + own;
            int occurrence = seen.merge(base, 1, Integer::sum);
            String name = occurrence == 1 ? base : base + " #" + occurrence;
            LineMap lineMap = unit.getLineMap();
            int first = (int) lineMap.getLineNumber(positions.getStartPosition(unit, tree));
            int last = (int) lineMap.getLineNumber(positions.getEndPosition(unit, tree) - 1);
            methods.add(new MethodSize(name, first, count(counted, first, last)));
            String enclosing = method;
            method = name;
            super.visitMethod(tree, null);
            method = enclosing;
            return null;
        }

        @Override
        public @Nullable Void visitLambdaExpression(LambdaExpressionTree tree, @Nullable Void unused) {
            typesOnly = false;
            return super.visitLambdaExpression(tree, null);
        }

        @Override
        public @Nullable Void visitMemberReference(MemberReferenceTree tree, @Nullable Void unused) {
            typesOnly = false;
            return super.visitMemberReference(tree, null);
        }
    }
}
