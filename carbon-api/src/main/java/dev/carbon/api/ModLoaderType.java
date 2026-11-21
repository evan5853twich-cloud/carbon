package dev.carbon.api;

/** Loader ecosystems Carbon can ingest. */
public enum ModLoaderType {
    /** A module written against Carbon's own API. */
    CARBON,
    /** A jar carrying {@code fabric.mod.json}. */
    FABRIC,
    /** A jar carrying {@code META-INF/neoforge.mods.toml}. */
    NEOFORGE;

    public static ModLoaderType fromId(String id) {
        if (id == null) return CARBON;
        return switch (id.toLowerCase()) {
            case "fabric", "fabricloader", "quilt" -> FABRIC;
            case "neoforge", "forge" -> NEOFORGE;
            default -> CARBON;
        };
    }
}
