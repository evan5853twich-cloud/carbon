package dev.carbon.ingame;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Small, read-only-ish bridge between the game and the files the desktop
 * launcher already owns: saved servers, the Microsoft session and launcher
 * preferences. Keeping this separate from the launcher module means the game
 * side never needs the Swing UI on its classpath.
 */
public final class CarbonData {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record Account(String username, String uuid) {
        public boolean signedIn() {
            return username != null && !username.isBlank();
        }
    }

    public record Server(String id, String name, String address, String loader,
                         String loaderVersion, String minecraftVersion, String lastPlayedAt,
                         int mods) {
        public String displayName() {
            return name == null || name.isBlank() ? address : name;
        }

        public String loaderLabel() {
            return switch (loader == null ? "" : loader.toLowerCase(Locale.ROOT)) {
                case "neoforge" -> "NeoForge " + safe(loaderVersion);
                case "fabric" -> "Fabric " + safe(loaderVersion);
                default -> "Vanilla";
            };
        }

        public boolean neoForge() {
            return "neoforge".equalsIgnoreCase(loader);
        }

        public boolean fabric() {
            return "fabric".equalsIgnoreCase(loader);
        }

        private static String safe(String value) {
            return value == null ? "" : value.trim();
        }
    }

    public record Settings(int memoryMb, int windowWidth, int windowHeight,
                           String installDir, String version) {}

    private CarbonData() {
    }

    public static Path carbonHome() {
        return Path.of(System.getProperty("user.home"), ".carbon");
    }

    public static Path settingsFile() {
        return carbonHome().resolve("launcher-settings.json");
    }

    public static Path sessionFile() {
        return carbonHome().resolve("session.json");
    }

    public static Path launchRequestFile() {
        return carbonHome().resolve("launch-request.json");
    }

    /** The installation root the launcher passed to this game process. */
    public static Path installRoot() {
        String property = System.getProperty("carbon.installDir", "").trim();
        if (!property.isBlank()) return Path.of(property).toAbsolutePath().normalize();
        Settings settings = settings();
        if (settings.installDir() != null && !settings.installDir().isBlank()) {
            return Path.of(settings.installDir()).toAbsolutePath().normalize();
        }
        String local = System.getenv("LOCALAPPDATA");
        if (local != null && !local.isBlank()) {
            return Path.of(local, "Carbon", "game").toAbsolutePath().normalize();
        }
        return Path.of(System.getProperty("user.home"), ".carbon", "game")
                .toAbsolutePath().normalize();
    }

    public static String currentProfileId() {
        return System.getProperty("carbon.profile.id", "").trim();
    }

    public static String currentAddress() {
        return System.getProperty("carbon.profile.address", "").trim();
    }

    public static Settings settings() {
        int memory = 4096;
        int width = 1000;
        int height = 600;
        String install = "";
        String version = "1.21.1";
        try {
            Path file = settingsFile();
            if (Files.isRegularFile(file)) {
                JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                memory = intValue(json, "memoryMb", memory);
                width = intValue(json, "windowWidth", width);
                height = intValue(json, "windowHeight", height);
                install = stringValue(json, "installDir", install);
                version = stringValue(json, "version", version);
            }
        } catch (Exception ignored) {
            // Defaults are better than a broken menu.
        }
        if (memory < 1024) memory = 4096;
        if (width < 640) width = 1000;
        if (height < 480) height = 600;
        return new Settings(memory, width, height, install, version);
    }

    public static void saveSettings(Settings settings) {
        try {
            Path file = settingsFile();
            Files.createDirectories(file.getParent());
            JsonObject json = new JsonObject();
            if (Files.isRegularFile(file)) {
                try {
                    json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                } catch (Exception ignored) {
                    json = new JsonObject();
                }
            }
            json.addProperty("memoryMb", Math.max(1024, settings.memoryMb()));
            json.addProperty("windowWidth", Math.max(640, settings.windowWidth()));
            json.addProperty("windowHeight", Math.max(480, settings.windowHeight()));
            if (settings.installDir() != null && !settings.installDir().isBlank()) {
                json.addProperty("installDir", settings.installDir());
            }
            json.addProperty("version", settings.version() == null ? "1.21.1" : settings.version());
            Files.writeString(file, GSON.toJson(json));
        } catch (Exception ignored) {
            // The menu stays usable even when the profile folder is read-only.
        }
    }

    public static Account account() {
        try {
            Path file = sessionFile();
            if (!Files.isRegularFile(file)) return new Account("", "");
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            return new Account(stringValue(json, "username", ""),
                    stringValue(json, "uuid", ""));
        } catch (Exception ignored) {
            return new Account("", "");
        }
    }

    public static List<Server> servers() {
        List<Server> servers = new ArrayList<>();
        Path profiles = installRoot().resolve("profiles");
        if (!Files.isDirectory(profiles)) return servers;
        try (Stream<Path> entries = Files.list(profiles)) {
            entries.filter(Files::isDirectory).forEach(directory -> {
                Path file = directory.resolve("profile.json");
                if (!Files.isRegularFile(file)) return;
                try {
                    JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                    String address = stringValue(json, "address", "");
                    if (address.isBlank()) return;
                    String id = stringValue(json, "id", directory.getFileName().toString());
                    int mods = countJars(directory.resolve("game").resolve("mods"));
                    servers.add(new Server(
                            id,
                            stringValue(json, "name", address),
                            address,
                            stringValue(json, "loader", "vanilla"),
                            stringValue(json, "loaderVersion", ""),
                            stringValue(json, "minecraftVersion", "1.21.1"),
                            stringValue(json, "lastPlayedAt", ""),
                            mods));
                } catch (Exception ignored) {
                    // One corrupt profile must not hide the rest.
                }
            });
        } catch (IOException ignored) {
            // Empty menu is the safe fallback.
        }
        servers.sort(Comparator
                .comparing((Server server) -> server.lastPlayedAt() == null
                        ? "" : server.lastPlayedAt())
                .reversed()
                .thenComparing(Server::displayName, String.CASE_INSENSITIVE_ORDER));
        return servers;
    }

    public static Optional<Server> currentServer() {
        String id = currentProfileId();
        if (id.isBlank()) return Optional.empty();
        return servers().stream().filter(server -> server.id().equals(id)).findFirst();
    }

    /**
     * Asks the desktop launcher to switch to another profile after this game
     * exits. The launcher consumes the file and starts the matching profile, so
     * loader and mod changes still go through the normal sync path.
     */
    public static boolean queueLaunch(Server server) {
        try {
            Path file = launchRequestFile();
            Files.createDirectories(file.getParent());
            JsonObject json = new JsonObject();
            json.addProperty("profileId", server.id());
            json.addProperty("address", server.address());
            json.addProperty("name", server.displayName());
            json.addProperty("requestedAt", Instant.now().toString());
            Files.writeString(file, GSON.toJson(json));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void open(Path path) {
        try {
            if (!Files.exists(path)) Files.createDirectories(path);
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(path.toFile());
            }
        } catch (Exception ignored) {
            // Opening a folder is a convenience, never a hard failure.
        }
    }

    public static String modsDirectory() {
        return installRoot().resolve("mods").toString();
    }

    private static int countJars(Path directory) {
        if (!Files.isDirectory(directory)) return 0;
        try (Stream<Path> files = Files.list(directory)) {
            return (int) files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)
                            .endsWith(".jar"))
                    .count();
        } catch (IOException ignored) {
            return 0;
        }
    }

    private static String stringValue(JsonObject json, String key, String fallback) {
        try {
            if (json != null && json.has(key) && !json.get(key).isJsonNull()) {
                return json.get(key).getAsString();
            }
        } catch (Exception ignored) {
            // Fall through.
        }
        return fallback;
    }

    private static int intValue(JsonObject json, String key, int fallback) {
        try {
            if (json != null && json.has(key) && !json.get(key).isJsonNull()) {
                return json.get(key).getAsInt();
            }
        } catch (Exception ignored) {
            // Fall through.
        }
        return fallback;
    }
}
