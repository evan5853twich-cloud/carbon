package dev.carbon.installer;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * First-play installer for the official Mojang game files Carbon needs.
 *
 * <p>Carbon compiles against Mojang's named classes, so the obfuscated client
 * jar is merged with the server jar and remapped to named using official
 * mappings. Libraries, assets and Windows natives come straight from Mojang's
 * version JSON. Everything is cached under one install directory and later
 * launches do no network work unless a file is missing or corrupt.
 */
public final class MinecraftInstaller {
    private static final String MANIFEST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
    private static final String TINY_REMAPPER =
            "https://maven.fabricmc.net/net/fabricmc/tiny-remapper/0.12.0/tiny-remapper-0.12.0-fat.jar";
    private static final String RESOURCES = "https://resources.download.minecraft.net/";
    private static final Gson GSON = new Gson();

    public record Result(Path root, String version, Path namedJar, Path classpathFile,
                         Path assetsDir, String assetIndex, Path gameDir, Path modsDir,
                         Path apiDir, Path bridgeDir) {}

    private final Path root;
    private final String os;
    private final String arch;
    private final InstallProgress progress;

    public MinecraftInstaller(Path root, InstallProgress progress) {
        this(root, progress, detectOs(), detectArch());
    }

    public MinecraftInstaller(Path root, InstallProgress progress, String os, String arch) {
        this.root = root.toAbsolutePath().normalize();
        this.progress = progress == null ? InstallProgress.silent() : progress;
        this.os = os;
        this.arch = arch;
    }

    public Result install(String version) throws Exception {
        Files.createDirectories(root);
        Path versionDir = root.resolve("versions").resolve(version);
        Files.createDirectories(versionDir);

        progress.update("Reading Minecraft version list", 2);
        JsonObject manifest = readManifest(root.resolve("version_manifest.json"));
        JsonElement versionUrl = findVersionUrl(manifest, version);
        if (versionUrl == null) {
            // A stale cached manifest is the usual cause; fetch a fresh one.
            Files.deleteIfExists(root.resolve("version_manifest.json"));
            manifest = readManifest(root.resolve("version_manifest.json"));
            versionUrl = findVersionUrl(manifest, version);
        }
        if (versionUrl == null) throw new IOException("Minecraft version " + version + " is not available");

        progress.update("Reading " + version + " metadata", 7);
        Path versionJsonFile = versionDir.resolve("version.json");
        JsonObject versionJson = readJsonFile(versionJsonFile,
                versionUrl.getAsString(), versionDir.resolve("version.json.part"));
        JsonObject downloads = versionJson.getAsJsonObject("downloads");

        progress.update("Downloading Minecraft jars", 12);
        Path client = downloadEntry(downloads, "client", versionDir.resolve("client-obfuscated.jar"));
        Path server = downloadEntry(downloads, "server", versionDir.resolve("server-obfuscated.jar"));
        Path clientMap = downloadEntry(downloads, "client_mappings", versionDir.resolve("client.txt"));
        Path serverMap = downloadEntry(downloads, "server_mappings", versionDir.resolve("server.txt"));

        Path merged = versionDir.resolve("merged-obfuscated.jar");
        if (!Files.isRegularFile(merged) || Files.size(merged) == 0) {
            progress.update("Merging client and server classes", 25);
            JarMerger.merge(client, server, merged);
        }

        Path mapping = versionDir.resolve("mojang.tiny");
        if (!Files.isRegularFile(mapping) || Files.size(mapping) == 0) {
            progress.update("Converting official mappings", 30);
            MojangMappings.convert(clientMap, serverMap, mapping, merged);
        }

        Path named = versionDir.resolve(version + "-named.jar");
        if (!Files.isRegularFile(named) || Files.size(named) == 0) {
            progress.update("Remapping Minecraft to Mojang names (first run only)", 38);
            remap(merged, named, mapping, versionDir);
        }

        progress.update("Downloading libraries and natives", 60);
        Path libraries = root.resolve("libraries");
        List<Path> classpath = new ArrayList<>();
        JsonArray librariesJson = versionJson.getAsJsonArray("libraries");
        if (librariesJson != null) {
            for (JsonElement element : librariesJson) {
                JsonObject library = element.getAsJsonObject();
                if (!libraryAllowed(library) || wrongNativeArchitecture(library)) continue;

                JsonObject libraryDownloads = library.getAsJsonObject("downloads");
                if (libraryDownloads == null) continue;
                JsonObject artifact = libraryDownloads.getAsJsonObject("artifact");
                if (artifact != null && artifact.has("path")) {
                    classpath.add(downloadArtifact(artifact, libraries.resolve(artifact.get("path").getAsString())));
                }

                // Older version JSONs describe natives as classifiers instead of
                // separate library entries.
                JsonObject natives = library.getAsJsonObject("natives");
                JsonObject classifiers = libraryDownloads.getAsJsonObject("classifiers");
                if (natives != null && classifiers != null && natives.has(os)) {
                    String classifier = natives.get(os).getAsString().replace("${arch}", arch);
                    JsonObject nativeArtifact = classifiers.getAsJsonObject(classifier);
                    if (nativeArtifact != null && nativeArtifact.has("path")) {
                        classpath.add(downloadArtifact(nativeArtifact,
                                libraries.resolve(nativeArtifact.get("path").getAsString())));
                    }
                }
            }
        }
        Path classpathFile = versionDir.resolve("classpath.txt");
        Files.writeString(classpathFile, classpath.stream()
                .map(path -> path.toAbsolutePath().normalize().toString())
                .reduce((a, b) -> a + "\n" + b).orElse("") + "\n", StandardCharsets.UTF_8);

        progress.update("Downloading assets", 80);
        JsonObject assetIndex = versionJson.getAsJsonObject("assetIndex");
        String assetId = assetIndex.has("id") ? assetIndex.get("id").getAsString() : version;
        Path assets = root.resolve("assets");
        Path indexPath = assets.resolve("indexes").resolve(assetId + ".json");
        String indexUrl = assetIndex.get("url").getAsString();
        Path indexFile = download(indexUrl, indexPath, string(assetIndex, "sha1"),
                longValue(assetIndex, "size"), "asset index " + assetId);
        JsonObject objects = JsonParser.parseString(Files.readString(indexFile))
                .getAsJsonObject().getAsJsonObject("objects");

        int total = objects.size();
        int done = 0;
        for (Map.Entry<String, JsonElement> entry : objects.entrySet()) {
            JsonObject info = entry.getValue().getAsJsonObject();
            String hash = info.get("hash").getAsString();
            Path object = assets.resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
            long size = longValue(info, "size");
            if (!Files.isRegularFile(object) || (size > 0 && Files.size(object) != size)) {
                download(RESOURCES + hash.substring(0, 2) + "/" + hash, object, hash, size, "asset " + entry.getKey());
            }
            if (++done % 50 == 0 || done == total) {
                progress.update("Downloading assets (" + done + "/" + total + ")",
                        80 + (int) (18L * done / Math.max(1, total)));
            }
        }

        Path gameDir = Files.createDirectories(root.resolve("run"));
        Path modsDir = Files.createDirectories(root.resolve("mods"));
        Path apiDir = Files.createDirectories(root.resolve("carbon-apis"));
        Path bridgeDir = Files.createDirectories(root.resolve("bridge"));
        Files.writeString(versionDir.resolve("installed-" + os + ".json"),
                "{\"version\":\"" + version + "\",\"installed\":\"" + Instant.now() + "\"}\n",
                StandardCharsets.UTF_8);

        progress.update("Minecraft " + version + " ready", 100);
        return new Result(root, version, named, classpathFile, assets, assetId,
                gameDir, modsDir, apiDir, bridgeDir);
    }

    private JsonObject readManifest(Path file) throws IOException, InterruptedException {
        if (Files.isRegularFile(file) && Files.size(file) > 0) {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        }
        String body = Downloads.getString(MANIFEST);
        Files.createDirectories(file.getParent());
        Files.writeString(file, body, StandardCharsets.UTF_8);
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private static JsonElement findVersionUrl(JsonObject manifest, String version) {
        JsonArray versions = manifest.getAsJsonArray("versions");
        if (versions == null) return null;
        for (JsonElement element : versions) {
            JsonObject entry = element.getAsJsonObject();
            if (version.equals(string(entry, "id"))) return entry.get("url");
        }
        return null;
    }

    private static JsonObject readJsonFile(Path file, String url, Path temporary)
            throws IOException, InterruptedException {
        if (Files.isRegularFile(file) && Files.size(file) > 0) {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        }
        String body = Downloads.getString(url);
        Files.createDirectories(file.getParent());
        Files.writeString(temporary, body, StandardCharsets.UTF_8);
        try {
            Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException noAtomic) {
            Files.move(temporary, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private static Path downloadEntry(JsonObject downloads, String key, Path target)
            throws IOException, InterruptedException {
        JsonObject entry = downloads.getAsJsonObject(key);
        if (entry == null || !entry.has("url")) {
            throw new IOException("Version metadata has no " + key + " download");
        }
        return download(entry.get("url").getAsString(), target,
                string(entry, "sha1"), longValue(entry, "size"), key);
    }

    private static Path downloadArtifact(JsonObject artifact, Path target)
            throws IOException, InterruptedException {
        return download(artifact.get("url").getAsString(), target,
                string(artifact, "sha1"), longValue(artifact, "size"), target.getFileName().toString());
    }

    private static Path download(String url, Path target, String sha1, long size, String label)
            throws IOException, InterruptedException {
        Path result = Downloads.download(url, target, sha1, size);
        return result;
    }

    private void remap(Path source, Path target, Path mappings, Path logDirectory) throws Exception {
        Path tools = Files.createDirectories(root.resolve("tools"));
        Path remapper = tools.resolve("tiny-remapper-fat.jar");
        if (!Files.isRegularFile(remapper) || Files.size(remapper) < 100_000) {
            progress.update("Downloading TinyRemapper", 34);
            Downloads.download(TINY_REMAPPER, remapper, null, 0);
        }

        List<String> command = List.of(javaExecutable(), "-jar", remapper.toString(),
                source.toString(), target.toString(), mappings.toString(), "official", "named");
        Path log = logDirectory.resolve("tiny-remapper.log");
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(root.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile());
        int exit = builder.start().waitFor();
        if (exit != 0 || !Files.isRegularFile(target)) {
            throw new IOException("TinyRemapper failed (exit " + exit + "); see " + log);
        }
    }

    private boolean libraryAllowed(JsonObject library) {
        JsonArray rules = library.getAsJsonArray("rules");
        if (rules == null || rules.isEmpty()) return true;
        boolean allowed = false;
        for (JsonElement element : rules) {
            JsonObject rule = element.getAsJsonObject();
            if (osMatches(rule.getAsJsonObject("os"))) {
                allowed = "allow".equals(string(rule, "action"));
            }
        }
        return allowed;
    }

    private boolean osMatches(JsonObject osRule) {
        if (osRule == null) return true;
        String name = string(osRule, "name");
        if (name != null && !name.equals(os)) return false;
        String architecture = string(osRule, "arch");
        if (architecture != null && !Pattern.matches(architecture, arch)) return false;
        String version = string(osRule, "version");
        return version == null || Pattern.matches(version, System.getProperty("os.version", ""));
    }

    /** Mojang's Windows native artifacts include x86 and ARM64 jars we must skip on x64. */
    private boolean wrongNativeArchitecture(JsonObject library) {
        String name = string(library, "name");
        if (name == null) return false;
        if (os.equals("windows") && arch.equals("64")) {
            return name.endsWith(":natives-windows-x86") || name.endsWith(":natives-windows-arm64");
        }
        if (os.equals("osx") && arch.equals("64") && name.endsWith(":natives-macos-arm64")) return true;
        return false;
    }

    private static String javaExecutable() {
        Path binary = Path.of(System.getProperty("java.home", ""), "bin",
                detectOs().equals("windows") ? "java.exe" : "java");
        return Files.isRegularFile(binary) ? binary.toAbsolutePath().toString() : "java";
    }

    public static String detectOs() {
        String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.contains("win")) return "windows";
        if (name.contains("mac") || name.contains("darwin")) return "osx";
        return "linux";
    }

    public static String detectArch() {
        String value = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        return value.contains("64") ? "64" : "x86";
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static long longValue(JsonObject object, String key) {
        String value = string(object, key);
        if (value == null) return 0;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    /** CLI used by the Gradle build to prepare a compile-only game jar. */
    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("Usage: MinecraftInstaller <version> <install-dir> [os]");
            System.exit(2);
            return;
        }
        String version = args[0];
        Path directory = Path.of(args[1]);
        InstallProgress printing = (stage, percent) ->
                System.out.printf("[%3d%%] %s%n", percent, stage);
        MinecraftInstaller installer = args.length > 2
                ? new MinecraftInstaller(directory, printing, args[2], detectArch())
                : new MinecraftInstaller(directory, printing);
        Result result = installer.install(version);
        System.out.println("GAME_JAR=" + result.namedJar().toAbsolutePath());
        System.out.println("CLASSPATH=" + result.classpathFile().toAbsolutePath());
    }
}
