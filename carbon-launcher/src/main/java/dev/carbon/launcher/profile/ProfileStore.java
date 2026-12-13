package dev.carbon.launcher.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Loads and persists the per-server profiles under {@code <install>/profiles}. */
public final class ProfileStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String PROFILE_FILE = "profile.json";

    private final Path installRoot;

    public ProfileStore(Path installRoot) {
        this.installRoot = installRoot.toAbsolutePath().normalize();
    }

    public Path installRoot() {
        return installRoot;
    }

    public Path profilesDir() {
        return installRoot.resolve("profiles");
    }

    public List<ServerProfile> loadAll() {
        List<ServerProfile> profiles = new ArrayList<>();
        if (!Files.isDirectory(profilesDir())) return profiles;
        try (Stream<Path> entries = Files.list(profilesDir())) {
            entries.filter(Files::isDirectory).forEach(directory -> {
                Path file = directory.resolve(PROFILE_FILE);
                if (!Files.isRegularFile(file)) return;
                try {
                    ServerProfile profile = GSON.fromJson(Files.readString(file), ServerProfile.class);
                    if (profile != null && profile.id != null && profile.address != null
                            && !profile.address.isBlank()) {
                        if (profile.minecraftVersion == null || profile.minecraftVersion.isBlank()) {
                            profile.minecraftVersion = "1.21.1";
                        }
                        profile.loader = ServerProfile.normalizeLoader(profile.loader);
                        profiles.add(profile);
                    }
                } catch (Exception ignored) {
                    // A broken profile must not hide the remaining servers.
                }
            });
        } catch (IOException ignored) {
            // Treat an unreadable folder as empty; creation will retry.
        }
        profiles.sort(Comparator
                .comparing((ServerProfile profile) -> profile.lastPlayedAt == null ? "" : profile.lastPlayedAt)
                .reversed()
                .thenComparing(ServerProfile::displayName, String.CASE_INSENSITIVE_ORDER));
        return profiles;
    }

    public Optional<ServerProfile> findByAddress(String address) {
        String normalized = ServerProfile.normalizeAddress(address);
        return loadAll().stream()
                .filter(profile -> profile.address.equalsIgnoreCase(normalized))
                .findFirst();
    }

    public ServerProfile create(String address, String name, String loader,
                                String loaderVersion, String minecraftVersion) throws IOException {
        ServerProfile profile = ServerProfile.create(address, name, loader, loaderVersion, minecraftVersion);
        if (profile.address.isBlank()) throw new IOException("Enter a server address first.");
        String baseId = profile.id;
        int suffix = 2;
        while (Files.exists(profile.profileDir(installRoot))) {
            profile.id = baseId + "-" + suffix++;
        }
        save(profile);
        return profile;
    }

    public void save(ServerProfile profile) throws IOException {
        Path directory = Files.createDirectories(profile.profileDir(installRoot));
        Files.createDirectories(profile.gameDir(installRoot));
        Files.createDirectories(profile.modsDir(installRoot));
        Files.createDirectories(profile.configDir(installRoot));
        Files.writeString(directory.resolve(PROFILE_FILE), GSON.toJson(profile));
    }

    public void delete(ServerProfile profile) throws IOException {
        Path directory = profile.profileDir(installRoot);
        if (!Files.exists(directory)) return;
        try (Stream<Path> paths = Files.walk(directory)) {
            List<Path> all = paths.sorted(Comparator.reverseOrder()).toList();
            for (Path path : all) Files.deleteIfExists(path);
        }
    }
}
