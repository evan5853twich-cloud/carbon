package dev.carbon.launcher.profile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Locale;

/**
 * One saved server: its loader, its Minecraft version and the folders that
 * belong to it. Profiles are deliberately independent from each other so a
 * Cobblemon server and a Create server can keep different mod sets without
 * fighting over the same {@code mods} directory.
 */
public final class ServerProfile {
    public String id;
    public String name;
    public String address;
    public String loader = "vanilla";
    public String loaderVersion = "";
    public String minecraftVersion = "1.21.1";
    public String createdAt;
    public String lastPlayedAt;
    public String packName;
    public String packSource;

    public static ServerProfile create(String address, String name, String loader,
                                       String loaderVersion, String minecraftVersion) {
        ServerProfile profile = new ServerProfile();
        String normalizedAddress = normalizeAddress(address);
        profile.name = name == null || name.isBlank() ? defaultName(normalizedAddress) : name.trim();
        profile.address = normalizedAddress;
        profile.loader = normalizeLoader(loader);
        profile.loaderVersion = loaderVersion == null ? "" : loaderVersion.trim();
        profile.minecraftVersion = minecraftVersion == null || minecraftVersion.isBlank()
                ? "1.21.1" : minecraftVersion.trim();
        profile.createdAt = Instant.now().toString();
        profile.id = slug(normalizedAddress, profile.loader);
        return profile;
    }

    public String displayName() {
        return name == null || name.isBlank() ? address : name;
    }

    public boolean isNeoForge() {
        return "neoforge".equals(loader);
    }

    public boolean isFabric() {
        return "fabric".equals(loader);
    }

    public String versionId() {
        if (isNeoForge() && loaderVersion != null && !loaderVersion.isBlank()) {
            return "neoforge-" + loaderVersion;
        }
        if (isFabric() && loaderVersion != null && !loaderVersion.isBlank()) {
            return "fabric-loader-" + loaderVersion + "-" + minecraftVersion;
        }
        return minecraftVersion;
    }

    public String loaderLabel() {
        return switch (loader == null ? "" : loader) {
            case "neoforge" -> loaderVersion == null || loaderVersion.isBlank()
                    ? "NeoForge" : "NeoForge " + loaderVersion;
            case "fabric" -> loaderVersion == null || loaderVersion.isBlank()
                    ? "Fabric" : "Fabric " + loaderVersion;
            default -> "Vanilla";
        };
    }

    public Path profileDir(Path installRoot) {
        return installRoot.resolve("profiles").resolve(id);
    }

    public Path gameDir(Path installRoot) {
        return profileDir(installRoot).resolve("game");
    }

    public Path modsDir(Path installRoot) {
        return gameDir(installRoot).resolve("mods");
    }

    public Path configDir(Path installRoot) {
        return profileDir(installRoot).resolve("pack");
    }

    public void touch() {
        lastPlayedAt = Instant.now().toString();
    }

    public static String normalizeAddress(String raw) {
        if (raw == null) return "";
        String value = raw.trim().replaceAll("\\s+", "");
        if (value.isEmpty()) return value;
        // Keep IPv6 literals in brackets intact; only add the default port to
        // plain host names.
        if (value.startsWith("[")) {
            return value.contains("]:") ? value : value + ":25565";
        }
        int colon = value.lastIndexOf(':');
        if (colon < 0 || value.indexOf(':') != colon) {
            return value + ":25565";
        }
        return value;
    }

    public static String normalizeLoader(String loader) {
        if (loader == null) return "vanilla";
        return switch (loader.trim().toLowerCase(Locale.ROOT)) {
            case "neoforge", "neo-forge", "neo" -> "neoforge";
            case "fabric" -> "fabric";
            default -> "vanilla";
        };
    }

    private static String defaultName(String address) {
        String host = address;
        int colon = address.lastIndexOf(':');
        if (colon > 0) host = address.substring(0, colon);
        return host.isBlank() ? "Server" : host;
    }

    private static String slug(String address, String loader) {
        String base = (address + "-" + loader).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (base.length() > 48) base = base.substring(0, 48);
        if (base.isBlank()) base = "server";
        return base + "-" + shortHash(address + "|" + loader);
    }

    private static String shortHash(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder text = new StringBuilder(6);
            for (int i = 0; i < 3; i++) text.append(String.format("%02x", hash[i] & 0xff));
            return text.toString();
        } catch (Exception ignored) {
            return "000000";
        }
    }
}
