package dev.carbon.compat.neoforge;

import dev.carbon.api.ModLoaderType;
import dev.carbon.api.ModuleDependency;
import dev.carbon.api.ModuleMetadata;
import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Translates {@code neoforge.mods.toml} / legacy {@code mods.toml}. */
public final class NeoForgeModParser {
    private NeoForgeModParser() {}

    public static ModuleMetadata parse(InputStream in) throws IOException {
        TomlParseResult result = Toml.parse(in);
        if (result.hasErrors()) {
            throw new IOException("Invalid mods.toml: " + result.errors().get(0));
        }
        TomlArray mods = result.getArray("mods");
        if (mods == null || mods.isEmpty()) {
            throw new IOException("mods.toml declares no [[mods]] entry");
        }

        TomlTable primary = mods.getTable(0);
        String id = primary.getString("modId");
        if (id == null) throw new IOException("mods.toml entry has no modId");

        ModuleMetadata.Builder builder = ModuleMetadata.builder(id)
                .name(primary.getString("displayName", () -> id))
                .version(primary.getString("version", () -> "0.0.0"))
                .description(primary.getString("description", () -> ""))
                .sourceLoader(ModLoaderType.NEOFORGE)
                .gameVersions("*");

        TomlArray dependencies = result.getArray("dependencies." + id);
        if (dependencies != null) {
            for (int i = 0; i < dependencies.size(); i++) {
                TomlTable dependency = dependencies.getTable(i);
                String depId = dependency.getString("modId");
                if (depId == null) continue;
                String range = dependency.getString("versionRange", () -> "*");
                if (depId.equals("minecraft")) {
                    builder.gameVersions(neoForgeRangeToCarbon(range));
                    continue;
                }
                if (depId.equals("neoforge") || depId.equals("forge") || depId.equals("java")) continue;
                boolean mandatory = dependency.getBoolean("mandatory", () -> true);
                builder.depends(mandatory
                        ? ModuleDependency.mandatory(depId, range)
                        : ModuleDependency.optional(depId, range));
            }
        }
        return builder.build();
    }

    /**
     * NeoForge uses Maven ranges such as {@code [1.21,1.22)}. Carbon ranges are
     * expressed as independent constraints, so we keep the lower bound and any
     * exclusive upper bound as a conservative approximation.
     */
    static String neoForgeRangeToCarbon(String range) {
        if (range == null || range.isBlank() || range.equals("*")) return "*";
        String trimmed = range.trim();
        if (!trimmed.startsWith("[") && !trimmed.startsWith("(")) return trimmed;

        String[] parts = trimmed.substring(1, Math.max(1, trimmed.length() - 1)).split(",");
        List<String> constraints = new java.util.ArrayList<>();
        if (parts.length > 0 && !parts[0].isBlank()) {
            constraints.add((trimmed.startsWith("(") ? ">" : ">=") + parts[0].trim());
        }
        if (parts.length > 1 && !parts[1].isBlank()) {
            constraints.add((trimmed.endsWith(")") ? "<" : "<=") + parts[1].trim());
        }
        return constraints.isEmpty() ? "*" : String.join(" ", constraints);
    }
}
