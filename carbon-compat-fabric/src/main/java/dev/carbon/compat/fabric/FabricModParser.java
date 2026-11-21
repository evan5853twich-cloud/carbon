package dev.carbon.compat.fabric;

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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Translates {@code fabric.mod.json} into Carbon's unified descriptor. */
public final class FabricModParser {
    private FabricModParser() {}

    public static ModuleMetadata parse(InputStream in) throws IOException {
        JsonObject json;
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) throw new IOException("fabric.mod.json must be an object");
            json = parsed.getAsJsonObject();
        }

        String id = json.has("id") ? json.get("id").getAsString() : null;
        if (id == null) throw new IOException("fabric.mod.json has no id");

        ModuleMetadata.Builder builder = ModuleMetadata.builder(id)
                .name(text(json, "name", id))
                .version(text(json, "version", "0.0.0"))
                .description(text(json, "description", ""))
                .environment(environment(text(json, "environment", "*")))
                .sourceLoader(dev.carbon.api.ModLoaderType.FABRIC);

        JsonObject entrypoints = json.has("entrypoints") && json.get("entrypoints").isJsonObject()
                ? json.get("entrypoints").getAsJsonObject() : null;
        if (entrypoints != null) {
            for (Map.Entry<String, JsonElement> entry : entrypoints.entrySet()) {
                String phase = entry.getKey();
                List<String> classes = new ArrayList<>();
                if (entry.getValue().isJsonArray()) {
                    for (JsonElement value : entry.getValue().getAsJsonArray()) {
                        if (value.isJsonObject() && value.getAsJsonObject().has("value")) {
                            classes.add(value.getAsJsonObject().get("value").getAsString());
                        } else if (value.isJsonPrimitive()) {
                            classes.add(value.getAsString());
                        }
                    }
                } else if (entry.getValue().isJsonPrimitive()) {
                    classes.add(entry.getValue().getAsString());
                }
                if (!classes.isEmpty()) builder.entrypoint(phase, classes.get(0));
            }
        }

        if (json.has("mixins") && json.get("mixins").isJsonArray()) {
            List<String> mixins = new ArrayList<>();
            for (JsonElement value : json.get("mixins").getAsJsonArray()) {
                mixins.add(value.isJsonObject()
                        ? value.getAsJsonObject().get("config").getAsString()
                        : value.getAsString());
            }
            builder.mixinList(mixins);
        }

        if (json.has("depends") && json.get("depends").isJsonObject()) {
            JsonObject depends = json.get("depends").getAsJsonObject();
            String minecraftRange = "*";
            for (Map.Entry<String, JsonElement> entry : depends.entrySet()) {
                String depId = entry.getKey();
                String range = entry.getValue().isJsonArray()
                        ? entry.getValue().getAsJsonArray().get(0).getAsString()
                        : entry.getValue().getAsString();
                if (depId.equals("minecraft")) {
                    minecraftRange = range;
                    continue;
                }
                if (depId.equals("fabricloader") || depId.equals("java")) continue;
                builder.depends(ModuleDependency.mandatory(depId, range));
            }
            builder.gameVersions(minecraftRange);
        }

        return builder.build();
    }

    private static CarbonEnvironment environment(String value) {
        return switch (value) {
            case "client" -> CarbonEnvironment.CLIENT;
            case "server" -> CarbonEnvironment.SERVER;
            default -> CarbonEnvironment.UNIVERSAL;
        };
    }

    private static String text(JsonObject json, String key, String fallback) {
        return json.has(key) && json.get(key).isJsonPrimitive()
                ? json.get(key).getAsString() : fallback;
    }
}
