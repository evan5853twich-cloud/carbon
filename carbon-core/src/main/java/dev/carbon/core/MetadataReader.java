package dev.carbon.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.ModuleDependency;
import dev.carbon.api.ModuleMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Reads Carbon's own {@code carbon-module.json} descriptor. */
public final class MetadataReader {
    public static final String DESCRIPTOR = "carbon-module.json";

    private MetadataReader() {}

    public static ModuleMetadata read(Path path) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return read(in);
        }
    }

    public static ModuleMetadata read(InputStream in) throws IOException {
        JsonElement parsed;
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            parsed = JsonParser.parseReader(reader);
        }
        if (!parsed.isJsonObject()) {
            throw new IOException("Module descriptor must be a JSON object");
        }
        return fromJson(parsed.getAsJsonObject());
    }

    public static Optional<ModuleMetadata> findInJar(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            JarEntry entry = file.getJarEntry(DESCRIPTOR);
            if (entry == null) return Optional.empty();
            try (InputStream in = file.getInputStream(entry)) {
                return Optional.of(read(in));
            }
        }
    }

    public static ModuleMetadata fromJson(JsonObject json) {
        String id = string(json, "id");
        if (id == null) throw new IllegalArgumentException("Descriptor is missing 'id'");

        ModuleMetadata.Builder builder = ModuleMetadata.builder(id)
                .name(string(json, "name"))
                .version(String.valueOf(stringOr(json, "version", "0.0.0")))
                .description(String.valueOf(stringOr(json, "description", "")))
                .environment(environment(stringOr(json, "environment", "universal")))
                .gameVersions(gameVersions(json.get("gameVersions")))
                .hotSwappable(bool(json, "hotSwappable", true))
                .requiresWorldReload(bool(json, "requiresWorldReload", false));

        JsonElement authors = json.get("authors");
        if (authors != null && authors.isJsonArray()) {
            List<String> values = new ArrayList<>();
            for (JsonElement element : authors.getAsJsonArray()) values.add(element.getAsString());
            builder.authors(values.toArray(String[]::new));
        } else if (authors != null && authors.isJsonPrimitive()) {
            builder.authors(authors.getAsString());
        }

        JsonElement entrypoints = json.get("entrypoints");
        if (entrypoints != null && entrypoints.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : entrypoints.getAsJsonObject().entrySet()) {
                builder.entrypoint(entry.getKey(), entry.getValue().getAsString());
            }
        }
        String main = string(json, "main");
        if (main != null) builder.main(main);

        JsonElement mixins = json.get("mixins");
        if (mixins != null && mixins.isJsonArray()) {
            List<String> values = new ArrayList<>();
            for (JsonElement element : mixins.getAsJsonArray()) values.add(element.getAsString());
            builder.mixinList(values);
        }

        JsonElement dependencies = json.get("depends");
        if (dependencies != null && dependencies.isJsonArray()) {
            for (JsonElement element : dependencies.getAsJsonArray()) {
                if (element.isJsonPrimitive()) {
                    builder.depends(ModuleDependency.mandatory(element.getAsString(), "*"));
                    continue;
                }
                JsonObject dependency = element.getAsJsonObject();
                String depId = string(dependency, "id");
                if (depId == null) continue;
                boolean optional = bool(dependency, "optional", false);
                String range = String.valueOf(stringOr(dependency, "version", "*"));
                String ordering = String.valueOf(stringOr(dependency, "ordering", "BEFORE"));
                ModuleDependency.Ordering parsed = ModuleDependency.Ordering.valueOf(ordering.toUpperCase());
                builder.depends(new ModuleDependency(depId, dev.carbon.api.VersionRange.parse(range),
                        !optional, parsed));
            }
        }

        return builder.build();
    }

    private static CarbonEnvironment environment(String value) {
        if (value == null) return CarbonEnvironment.UNIVERSAL;
        return switch (value.toLowerCase()) {
            case "client" -> CarbonEnvironment.CLIENT;
            case "server" -> CarbonEnvironment.SERVER;
            default -> CarbonEnvironment.UNIVERSAL;
        };
    }

    private static String gameVersions(JsonElement element) {
        if (element == null) return "*";
        if (element.isJsonPrimitive()) return element.getAsString();
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            List<String> values = new ArrayList<>();
            for (JsonElement item : array) values.add(item.getAsString());
            return String.join(" || ", values);
        }
        return "*";
    }

    private static String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    private static String stringOr(JsonObject json, String key, String fallback) {
        String value = string(json, key);
        return value == null ? fallback : value;
    }

    private static boolean bool(JsonObject json, String key, boolean fallback) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsBoolean() : fallback;
    }
}
