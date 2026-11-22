package dev.carbon.installer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Converts Mojang's named→obfuscated text mappings into tiny v2
 * (obfuscated→named), which tiny-remapper consumes. This is the Java equivalent
 * of tools/mojang_to_tiny.py so public users do not need Python installed.
 */
final class MojangMappings {
    private static final Map<String, String> PRIMITIVES = Map.of(
            "void", "V", "boolean", "Z", "byte", "B", "char", "C",
            "short", "S", "int", "I", "long", "J", "float", "F", "double", "D");
    private static final Pattern METHOD = Pattern.compile(
            "^(?:\\d+:\\d+:)?(.*?)\\s+([\\w$<>]+)\\((.*)\\)$");

    private MojangMappings() {}

    static void convert(Path client, Path server, Path output, Path mergedJar) throws IOException {
        Map<String, String> classMap = new HashMap<>();
        for (Path path : List.of(client, server)) {
            for (Line line : readLines(path)) {
                if (!line.member()) classMap.put(internal(line.left()), internal(stripColon(line.right())));
            }
        }

        Map<String, String> classes = new LinkedHashMap<>();
        Map<String, Map<String, String>> members = new HashMap<>();
        for (Path path : List.of(client, server)) parse(path, classMap, classes, members);

        List<String> lines = new ArrayList<>();
        lines.add("tiny\t2\t0\tofficial\tnamed");
        for (Map.Entry<String, String> entry : new SortedMapView<>(classes).entries()) {
            lines.add("c\t" + entry.getKey() + "\t" + entry.getValue());
            Map<String, String> own = members.getOrDefault(entry.getKey(), Map.of());
            for (String key : new SortedMapView<>(own).keys()) {
                int split = key.indexOf('\u0000', 2);
                String kind = key.substring(0, 1);
                String descriptor = key.substring(2, split);
                String obfuscated = key.substring(split + 1);
                lines.add("\t" + kind + "\t" + descriptor + "\t" + obfuscated
                        + "\t" + own.get(key));
            }
        }
        Files.writeString(output, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        patchMissingInnerClasses(output, mergedJar);
    }

    private static void parse(Path path, Map<String, String> classMap,
                              Map<String, String> classes,
                              Map<String, Map<String, String>> members) throws IOException {
        String current = null;
        for (Line line : readLines(path)) {
            if (!line.member()) {
                current = internal(stripColon(line.right()));
                classes.putIfAbsent(current, internal(line.left()));
                continue;
            }
            if (current == null) continue;

            Matcher method = METHOD.matcher(line.left());
            if (method.matches()) {
                StringBuilder descriptor = new StringBuilder("(");
                for (String parameter : method.group(3).split(",", -1)) {
                    if (!parameter.isBlank()) descriptor.append(descriptor(parameter, classMap));
                }
                descriptor.append(')').append(descriptor(method.group(1), classMap));
                members.computeIfAbsent(current, key -> new LinkedHashMap<>())
                        .putIfAbsent("m\u0000" + descriptor + "\u0000" + line.right(), method.group(2));
                continue;
            }

            int space = line.left().lastIndexOf(' ');
            if (space > 0) {
                String type = line.left().substring(0, space);
                String name = line.left().substring(space + 1);
                members.computeIfAbsent(current, key -> new LinkedHashMap<>())
                        .putIfAbsent("f\u0000" + descriptor(type, classMap) + "\u0000" + line.right(), name);
            }
        }
    }

    private static String descriptor(String type, Map<String, String> classMap) {
        String value = type.trim();
        int arrays = 0;
        while (value.endsWith("[]")) {
            value = value.substring(0, value.length() - 2);
            arrays++;
        }
        String base = PRIMITIVES.containsKey(value) ? PRIMITIVES.get(value)
                : "L" + classMap.getOrDefault(internal(value), internal(value)) + ";";
        return "[".repeat(arrays) + base;
    }

    private static List<Line> readLines(Path path) throws IOException {
        List<Line> lines = new ArrayList<>();
        for (String raw : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            if (raw.isBlank() || raw.stripLeading().startsWith("#")) continue;
            int split = raw.indexOf(" -> ");
            if (split < 0) continue;
            lines.add(new Line(raw.startsWith(" "), raw.substring(0, split).trim(),
                    raw.substring(split + 4).trim()));
        }
        return lines;
    }

    /** Re-creates inner-class names Yarn/Mojang mappings occasionally omit. */
    private static void patchMissingInnerClasses(Path mapping, Path jar) throws IOException {
        List<String> lines = new ArrayList<>(Files.readAllLines(mapping, StandardCharsets.UTF_8));
        Map<String, String> known = new HashMap<>();
        for (String line : lines) {
            if (!line.startsWith("c\t")) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length >= 3) known.put(parts[1], parts[2]);
        }

        List<String> jarClasses = new ArrayList<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().endsWith(".class")) {
                    jarClasses.add(entry.getName().substring(0, entry.getName().length() - 6));
                }
            }
        }

        List<String> additions = new ArrayList<>();
        for (String name : jarClasses) {
            if (!name.contains("$") || known.containsKey(name)) continue;
            String base = name.substring(0, name.indexOf('$'));
            String mappedBase = known.get(base);
            if (mappedBase != null) {
                additions.add("c\t" + name + "\t" + mappedBase + name.substring(base.length()));
            }
        }
        if (additions.isEmpty()) return;

        int insertAt = 0;
        while (insertAt < lines.size() && !lines.get(insertAt).startsWith("\t")) insertAt++;
        lines.addAll(insertAt, additions);
        Files.writeString(mapping, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    }

    private static String internal(String name) {
        return name.strip().replace('.', '/');
    }

    private static String stripColon(String name) {
        return name.endsWith(":") ? name.substring(0, name.length() - 1) : name;
    }

    private record Line(boolean member, String left, String right) {}

    /** Sorted view without mutating the insertion-ordered source maps. */
    private static final class SortedMapView<V> {
        private final Map<String, V> source;

        private SortedMapView(Map<String, V> source) {
            this.source = source;
        }

        List<Map.Entry<String, V>> entries() {
            return source.entrySet().stream()
                    .sorted(Comparator.comparing(Map.Entry::getKey))
                    .toList();
        }

        List<String> keys() {
            return source.keySet().stream().sorted().toList();
        }
    }
}
