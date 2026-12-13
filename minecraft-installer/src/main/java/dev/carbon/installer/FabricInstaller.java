package dev.carbon.installer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Installs a real Fabric loader profile from Fabric Meta. Fabric needs no
 * patcher process: the loader, intermediary mappings and Mixin jars are plain
 * Maven artifacts, and the vanilla client jar stays on the classpath.
 */
public final class FabricInstaller {
    public static final String DEFAULT_LOADER = "0.16.14";
    private static final String META = "https://meta.fabricmc.net/v2/versions/loader";
    private static final String MAVEN = "https://maven.fabricmc.net/";

    public record Result(Path root, String versionId, String loaderVersion,
                         String minecraftVersion, Path versionJson, Path loaderJar) {}

    private final Path root;
    private final InstallProgress progress;

    public FabricInstaller(Path root, InstallProgress progress) {
        this.root = root.toAbsolutePath().normalize();
        this.progress = progress == null ? InstallProgress.silent() : progress;
    }

    public static String latestLoader(String minecraftVersion) {
        try {
            JsonArray versions = JsonParser.parseString(Downloads.getString(
                            META + "/" + minecraftVersion))
                    .getAsJsonArray();
            if (!versions.isEmpty()) {
                return versions.get(0).getAsJsonObject()
                        .getAsJsonObject("loader").get("version").getAsString();
            }
        } catch (Exception ignored) {
            // The caller falls back to DEFAULT_LOADER.
        }
        return DEFAULT_LOADER;
    }

    public Result install(String loaderVersion, String minecraftVersion)
            throws IOException, InterruptedException {
        String loader = loaderVersion == null || loaderVersion.isBlank()
                ? DEFAULT_LOADER : loaderVersion.trim();
        String mcVersion = minecraftVersion == null || minecraftVersion.isBlank()
                ? "1.21.1" : minecraftVersion.trim();
        String versionId = "fabric-loader-" + loader + "-" + mcVersion;
        Path versionJson = root.resolve("versions").resolve(versionId).resolve(versionId + ".json");
        Path loaderJar = root.resolve("libraries").resolve("net").resolve("fabricmc")
                .resolve("fabric-loader").resolve(loader)
                .resolve("fabric-loader-" + loader + ".jar");

        if (Files.isRegularFile(versionJson) && Files.isRegularFile(loaderJar)) {
            progress.update("Fabric " + loader + " is already installed", 100);
            return new Result(root, versionId, loader, mcVersion, versionJson, loaderJar);
        }

        progress.update("Preparing vanilla " + mcVersion + " files for Fabric", 5);
        VanillaLayout.prepare(root, mcVersion);

        progress.update("Downloading Fabric " + loader + " profile", 15);
        String profileUrl = META + "/" + mcVersion + "/" + loader + "/profile/json";
        byte[] body = Downloads.get(profileUrl);
        JsonObject profile = JsonParser.parseString(new String(body, StandardCharsets.UTF_8))
                .getAsJsonObject();
        Path versionDir = Files.createDirectories(root.resolve("versions").resolve(versionId));
        Files.write(versionDir.resolve(versionId + ".json"), body);

        JsonArray libraries = profile.getAsJsonArray("libraries");
        if (libraries == null) {
            throw new IOException("Fabric Meta returned a profile without libraries.");
        }
        int index = 0;
        for (JsonElement element : libraries) {
            JsonObject library = element.getAsJsonObject();
            String name = library.has("name") ? library.get("name").getAsString() : null;
            if (name == null) continue;
            Path target = root.resolve("libraries").resolve(mavenPath(name));
            String base = library.has("url") ? library.get("url").getAsString() : MAVEN;
            if (!base.endsWith("/")) base += "/";
            if (!Files.isRegularFile(target) || Files.size(target) == 0) {
                String url = base + mavenPath(name);
                String sha1 = library.has("sha1") ? library.get("sha1").getAsString() : null;
                long size = library.has("size") ? library.get("size").getAsLong() : 0;
                progress.update("Downloading Fabric libraries (" + (++index) + "/"
                        + libraries.size() + ")", 20 + (int) (65.0 * index / libraries.size()));
                Downloads.download(url, target, sha1, size);
            }
        }

        if (!Files.isRegularFile(loaderJar)) {
            throw new IOException("Fabric loader jar was not downloaded: " + loaderJar);
        }
        progress.update("Fabric " + loader + " ready", 100);
        return new Result(root, versionId, loader, mcVersion, versionJson, loaderJar);
    }

    private static String mavenPath(String name) {
        String coordinate = name;
        String extension = "jar";
        int at = coordinate.indexOf('@');
        if (at >= 0) {
            extension = coordinate.substring(at + 1);
            coordinate = coordinate.substring(0, at);
        }
        String[] parts = coordinate.split(":");
        if (parts.length < 3) return coordinate.replace(':', '/');
        String group = parts[0].replace('.', '/');
        String artifact = parts[1];
        String version = parts[2];
        String classifier = parts.length > 3 ? "-" + parts[3] : "";
        return group + "/" + artifact + "/" + version + "/" + artifact + "-" + version
                + classifier + "." + extension;
    }

    public static String javaBinary() {
        String home = System.getProperty("carbon.java.home", System.getProperty("java.home", ""));
        String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        Path binary = Path.of(home, "bin", executable);
        return Files.isRegularFile(binary) ? binary.toAbsolutePath().toString() : executable;
    }
}
