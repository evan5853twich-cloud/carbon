package dev.carbon.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Carbon's unified module descriptor. Fabric/NeoForge metadata is translated
 * into this shape by the compatibility adapters so the core only ever reasons
 * about one format.
 */
public final class ModuleMetadata {
    private final String id;
    private final String name;
    private final String version;
    private final String description;
    private final List<String> authors;
    private final CarbonEnvironment environment;
    private final VersionRange gameVersions;
    private final ModLoaderType sourceLoader;
    private final List<ModuleDependency> dependencies;
    private final Map<String, String> entrypoints;
    private final List<String> mixins;
    private final boolean hotSwappable;
    private final boolean requiresWorldReload;

    private ModuleMetadata(Builder builder) {
        this.id = Objects.requireNonNull(builder.id, "Module id is required");
        this.name = builder.name == null ? builder.id : builder.name;
        this.version = builder.version == null ? "0.0.0" : builder.version;
        this.description = builder.description == null ? "" : builder.description;
        this.authors = List.copyOf(builder.authors);
        this.environment = builder.environment == null ? CarbonEnvironment.UNIVERSAL : builder.environment;
        this.gameVersions = builder.gameVersions == null ? VersionRange.ALL : builder.gameVersions;
        this.sourceLoader = builder.sourceLoader == null ? ModLoaderType.CARBON : builder.sourceLoader;
        this.dependencies = List.copyOf(builder.dependencies);
        this.entrypoints = Map.copyOf(builder.entrypoints);
        this.mixins = List.copyOf(builder.mixins);
        this.hotSwappable = builder.hotSwappable;
        this.requiresWorldReload = builder.requiresWorldReload;
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public String id() { return id; }
    public String name() { return name; }
    public String version() { return version; }
    public String description() { return description; }
    public List<String> authors() { return authors; }
    public CarbonEnvironment environment() { return environment; }
    public VersionRange gameVersions() { return gameVersions; }
    public ModLoaderType sourceLoader() { return sourceLoader; }
    public List<ModuleDependency> dependencies() { return dependencies; }
    public Map<String, String> entrypoints() { return entrypoints; }
    public List<String> mixins() { return mixins; }
    public boolean hotSwappable() { return hotSwappable; }
    public boolean requiresWorldReload() { return requiresWorldReload; }

    public String entrypoint(String phase) {
        String value = entrypoints.get(phase);
        if (value == null && !phase.equals("main")) value = entrypoints.get("main");
        return value;
    }

    public static final class Builder {
        private final String id;
        private String name;
        private String version;
        private String description;
        private final List<String> authors = new ArrayList<>();
        private CarbonEnvironment environment;
        private VersionRange gameVersions;
        private ModLoaderType sourceLoader;
        private final List<ModuleDependency> dependencies = new ArrayList<>();
        private final Map<String, String> entrypoints = new LinkedHashMap<>();
        private final List<String> mixins = new ArrayList<>();
        private boolean hotSwappable = true;
        private boolean requiresWorldReload;

        private Builder(String id) {
            this.id = Objects.requireNonNull(id, "id");
            if (!id.matches("[a-z0-9_-]+")) {
                throw new IllegalArgumentException("Invalid module id '" + id + "'");
            }
        }

        public Builder name(String value) { this.name = value; return this; }
        public Builder version(String value) { this.version = value; return this; }
        public Builder description(String value) { this.description = value; return this; }
        public Builder authors(String... values) { this.authors.addAll(List.of(values)); return this; }
        public Builder environment(CarbonEnvironment value) { this.environment = value; return this; }
        public Builder gameVersions(String value) { this.gameVersions = new VersionRange(value); return this; }
        public Builder gameVersions(VersionRange value) { this.gameVersions = value; return this; }
        public Builder sourceLoader(ModLoaderType value) { this.sourceLoader = value; return this; }
        public Builder depends(ModuleDependency value) { this.dependencies.add(value); return this; }
        public Builder depends(String id, String range) { return depends(ModuleDependency.mandatory(id, range)); }
        public Builder entrypoint(String phase, String className) {
            this.entrypoints.put(phase, className);
            return this;
        }
        public Builder main(String className) { return entrypoint("main", className); }
        public Builder mixins(String... values) {
            for (String value : values) {
                if (!this.mixins.contains(value)) this.mixins.add(value);
            }
            return this;
        }
        public Builder mixinList(List<String> values) { this.mixins.addAll(values); return this; }
        public Builder hotSwappable(boolean value) { this.hotSwappable = value; return this; }
        public Builder requiresWorldReload(boolean value) { this.requiresWorldReload = value; return this; }

        public ModuleMetadata build() {
            return new ModuleMetadata(this);
        }
    }

    @Override
    public String toString() {
        return id + "@" + version + " [" + sourceLoader + "]";
    }
}
