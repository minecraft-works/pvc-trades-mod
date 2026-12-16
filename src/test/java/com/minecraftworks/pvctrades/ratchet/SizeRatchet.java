package com.minecraftworks.pvctrades.ratchet;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import com.minecraftworks.pvctrades.ratchet.JavaSource.Measured;
import com.minecraftworks.pvctrades.ratchet.JavaSource.MethodSize;

/**
 * The size ratchet (docs/adr/0002-ratchets.md): a main source file holds at most {@value #FILE_LIMIT} lines of code
 * and a method at most {@value #METHOD_LIMIT}. Today's offenders are listed in {@value #BASELINE} with their size,
 * which may only shrink: a new offender, a grown one, a shrunk one (lower its entry) and an entry no longer needed
 * all fail.
 */
final class SizeRatchet {
    static final int FILE_LIMIT = 400;
    static final int METHOD_LIMIT = 75;
    static final String BASELINE = "ratchets/size-baseline.json";

    private SizeRatchet() {}

    /** A whole file ({@code method} null) or a method over its limit. */
    record Offender(String path, @Nullable String method, int line, int lines, int limit) {}

    /** Lines of code allowed per file, and per method by file and then name. */
    record Baseline(SortedMap<String, Integer> files, SortedMap<String, SortedMap<String, Integer>> methods) {
        static Baseline empty() {
            return new Baseline(new TreeMap<>(), new TreeMap<>());
        }

        static Baseline fromJson(JsonElement json) {
            Baseline baseline = empty();
            JsonObject object = json.getAsJsonObject();
            for (Map.Entry<String, JsonElement> file :
                    object.getAsJsonObject("files").entrySet()) {
                baseline.files.put(file.getKey(), file.getValue().getAsInt());
            }
            for (Map.Entry<String, JsonElement> file :
                    object.getAsJsonObject("methods").entrySet()) {
                for (Map.Entry<String, JsonElement> method :
                        file.getValue().getAsJsonObject().entrySet()) {
                    baseline.put(
                            file.getKey(), method.getKey(), method.getValue().getAsInt());
                }
            }
            return baseline;
        }

        Map<String, Object> toJson() {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("files", files);
            json.put("methods", methods);
            return json;
        }

        @Nullable Integer allowed(String path, @Nullable String method) {
            if (method == null) {
                return files.get(path);
            }
            SortedMap<String, Integer> inFile = methods.get(path);
            return inFile == null ? null : inFile.get(method);
        }

        void put(String path, @Nullable String method, int lines) {
            if (method == null) {
                files.put(path, lines);
            } else {
                methods.computeIfAbsent(path, ignored -> new TreeMap<>()).put(method, lines);
            }
        }
    }

    /** Every file and method over its limit. */
    static List<Offender> offenders(Map<String, Measured> measured) {
        List<Offender> offenders = new ArrayList<>();
        for (Map.Entry<String, Measured> file : measured.entrySet()) {
            String path = file.getKey();
            if (file.getValue().lines() > FILE_LIMIT) {
                offenders.add(new Offender(path, null, 1, file.getValue().lines(), FILE_LIMIT));
            }
            for (MethodSize method : file.getValue().methods()) {
                if (method.lines() > METHOD_LIMIT) {
                    offenders.add(new Offender(path, method.name(), method.line(), method.lines(), METHOD_LIMIT));
                }
            }
        }
        return offenders;
    }

    /**
     * What is wrong with today's offenders against the baseline, one line each: new (over the limit, not listed),
     * grown (longer than listed), shrunk (shorter than listed) and fixed (listed but no longer over the limit, renamed
     * or removed).
     */
    static List<String> problems(List<Offender> offenders, Baseline baseline) {
        List<String> problems = new ArrayList<>();
        Set<String> current = new HashSet<>();
        for (Offender offender : offenders) {
            current.add(key(offender.path, offender.method));
            Integer allowed = baseline.allowed(offender.path, offender.method);
            String what = where(offender.path, offender.method, offender.line) + ": " + offender.lines + " lines";
            if (allowed == null) {
                problems.add(what + ", over the limit of " + offender.limit + ": split it");
            } else if (offender.lines > allowed) {
                problems.add(what + ", grown from " + allowed + " in " + BASELINE + ": split it");
            } else if (offender.lines < allowed) {
                problems.add(what + ", down from " + allowed + ": run " + Project.SHRINK_COMMAND);
            }
        }
        baseline.files.forEach((path, lines) -> fixed(problems, current, path, null, lines));
        baseline.methods.forEach(
                (path, methods) -> methods.forEach((name, lines) -> fixed(problems, current, path, name, lines)));
        return problems;
    }

    /** The baseline shrunk to today's offenders: shorter ones lowered, fixed ones dropped, nothing added or raised. */
    static Baseline shrink(List<Offender> offenders, Baseline baseline) {
        Baseline shrunk = Baseline.empty();
        for (Offender offender : offenders) {
            Integer allowed = baseline.allowed(offender.path, offender.method);
            if (allowed != null) {
                shrunk.put(offender.path, offender.method, Math.min(allowed, offender.lines));
            }
        }
        return shrunk;
    }

    private static void fixed(
            List<String> problems, Set<String> current, String path, @Nullable String method, int lines) {
        if (!current.contains(key(path, method))) {
            problems.add(where(path, method, 0) + ": in " + BASELINE + " (" + lines + ") but no longer over the limit,"
                    + " renamed or removed: run " + Project.SHRINK_COMMAND + " (move the entry by hand when renamed)");
        }
    }

    private static String key(String path, @Nullable String method) {
        return method == null ? path : path + "\n" + method;
    }

    private static String where(String path, @Nullable String method, int line) {
        String at = line > 0 ? path + ":" + line : path;
        return method == null ? at + " file" : at + " method " + method;
    }
}
