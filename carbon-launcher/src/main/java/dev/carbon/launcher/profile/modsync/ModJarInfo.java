package dev.carbon.launcher.profile.modsync;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads every mod id a jar provides, including NeoForge jar-in-jar libraries.
 *
 * <p>Server channels are namespaced by mod id, but a single distribution jar
 * can contain several mods. Scanning nested jars means Carbon can recognise
 * that, for example, Create already supplies Ponder.</p>
 */
public record ModJarInfo(Set<String> modIds, Set<String> topLevelIds, String name, String version) {
    private static final Pattern TOML_MOD_ID = Pattern.compile(
            "(?m)^\\s*modId\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern TOML_DISPLAY_NAME = Pattern.compile(
            "(?m)^\\s*displayName\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final Pattern TOML_VERSION = Pattern.compile(
            "(?m)^\\s*version\\s*=\\s*[\"']([^\"']+)[\"']");
    private static final int MAX_NESTING = 3;

    public static ModJarInfo empty() {
        return new ModJarInfo(Set.of(), Set.of(), "", "");
    }

    public static ModJarInfo read(Path jar) {
        if (jar == null || !Files.isRegularFile(jar)) return empty();
        try (JarFile file = new JarFile(jar.toFile())) {
            MutableInfo info = new MutableInfo();
            readDescriptors(file, info);
            for (JarEntry entry : java.util.Collections.list(file.entries())) {
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith("META-INF/")
                        || !name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    continue;
                }
                try (InputStream input = file.getInputStream(entry)) {
                    scanArchive(input.readAllBytes(), 1, info);
                } catch (Exception ignored) {
                    // One malformed nested jar must not hide the outer mod.
                }
            }
            return info.toInfo();
        } catch (Exception ignored) {
            return empty();
        }
    }

    /** Maps every mod id provided by enabled jars to the jar that provides it. */
    public static Map<String, Path> scanInstalled(Path modsDir) {
        Map<String, Path> result = new TreeMap<>();
        if (modsDir == null || !Files.isDirectory(modsDir)) return result;
        try (var files = Files.list(modsDir)) {
            List<Path> jars = files
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted()
                    .toList();
            for (Path jar : jars) {
                ModJarInfo info = read(jar);
                for (String id : info.modIds()) result.putIfAbsent(id, jar);
            }
        } catch (IOException ignored) {
            // An unreadable mods folder simply means no ids are known yet.
        }
        return result;
    }

    private static void readDescriptors(JarFile file, MutableInfo info) {
        JarEntry fabric = file.getJarEntry("fabric.mod.json");
        if (fabric != null) {
            try (InputStream input = file.getInputStream(fabric)) {
                readFabric(input.readAllBytes(), info, true);
            } catch (Exception ignored) {
                // Try the NeoForge descriptor next.
            }
        }
        JarEntry neoForge = file.getJarEntry("META-INF/neoforge.mods.toml");
        if (neoForge == null) neoForge = file.getJarEntry("META-INF/mods.toml");
        if (neoForge != null) {
            try (InputStream input = file.getInputStream(neoForge)) {
                readToml(input.readAllBytes(), info, true);
            } catch (Exception ignored) {
                // A jar with no readable descriptor is simply not a mod.
            }
        }
    }

    private static void scanArchive(byte[] bytes, int depth, MutableInfo info) {
        if (depth > MAX_NESTING) return;
        try (JarInputStream jar = new JarInputStream(new ByteArrayInputStream(bytes))) {
            JarEntry entry;
            while ((entry = jar.getNextJarEntry()) != null) {
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (name.equals("fabric.mod.json")) {
                    readFabric(readAll(jar), info, false);
                } else if (name.equals("META-INF/neoforge.mods.toml")
                        || name.equals("META-INF/mods.toml")) {
                    readToml(readAll(jar), info, false);
                } else if (name.startsWith("META-INF/")
                        && name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    byte[] nested = readAll(jar);
                    if (nested.length > 0) scanArchive(nested, depth + 1, info);
                }
            }
        } catch (Exception ignored) {
            // Ignore nested archives that are not mods.
        }
    }

    private static void readFabric(byte[] bytes, MutableInfo info, boolean topLevel) {
        try {
            JsonElement parsed = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) return;
            JsonObject json = parsed.getAsJsonObject();
            String id = string(json, "id");
            if (id != null && !id.isBlank()) info.add(id, topLevel);
            if (info.name.isBlank() && json.has("name") && json.get("name").isJsonPrimitive()) {
                info.name = json.get("name").getAsString();
            }
            if (info.version.isBlank() && json.has("version") && json.get("version").isJsonPrimitive()) {
                info.version = json.get("version").getAsString();
            }
            if (json.has("provides") && json.get("provides").isJsonArray()) {
                for (JsonElement element : json.getAsJsonArray("provides")) {
                    if (element.isJsonPrimitive()) info.add(element.getAsString(), topLevel);
                }
            }
        } catch (Exception ignored) {
            // Not a valid Fabric descriptor.
        }
    }

    private static void readToml(byte[] bytes, MutableInfo info, boolean topLevel) {
        try {
            String toml = new String(bytes, StandardCharsets.UTF_8);
            // Dependencies also use "modId"; stop before the first dependency table.
            int dependencies = indexOfIgnoreCase(toml, "[[dependencies");
            if (dependencies >= 0) toml = toml.substring(0, dependencies);
            Matcher ids = TOML_MOD_ID.matcher(toml);
            while (ids.find()) {
                String id = ids.group(1);
                if (id != null && !id.isBlank() && !"minecraft".equals(id)
                        && !"neoforge".equals(id) && !"forge".equals(id) && !"java".equals(id)) {
                    info.add(id, topLevel);
                }
            }
            if (info.name.isBlank()) {
                Matcher name = TOML_DISPLAY_NAME.matcher(toml);
                if (name.find()) info.name = name.group(1);
            }
            if (info.version.isBlank()) {
                Matcher version = TOML_VERSION.matcher(toml);
                if (version.find()) info.version = version.group(1);
            }
        } catch (Exception ignored) {
            // Not a valid TOML descriptor.
        }
    }

    private static int indexOfIgnoreCase(String text, String needle) {
        return text.toLowerCase(Locale.ROOT).indexOf(needle.toLowerCase(Locale.ROOT));
    }

    private static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        input.transferTo(output);
        return output.toByteArray();
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static final class MutableInfo {
        private final Set<String> ids = new LinkedHashSet<>();
        private final Set<String> topLevelIds = new LinkedHashSet<>();
        private String name = "";
        private String version = "";

        private void add(String id, boolean topLevel) {
            if (id == null || id.isBlank()) return;
            ids.add(id);
            if (topLevel) topLevelIds.add(id);
        }

        private ModJarInfo toInfo() {
            return new ModJarInfo(Set.copyOf(ids), Set.copyOf(topLevelIds),
                    name == null ? "" : name, version == null ? "" : version);
        }
    }
}
