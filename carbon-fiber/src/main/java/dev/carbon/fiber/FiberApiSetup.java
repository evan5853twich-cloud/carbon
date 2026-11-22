package dev.carbon.fiber;

import dev.carbon.api.CarbonLogger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * One-time provisioning of the loader APIs that live mod jars compile against.
 * Fabric API ships as a jar-in-jar container, so its nested modules are
 * unpacked into the Fabric API directory before they can be used as classpath
 * entries. NeoForge's FML classes live in the loader jar, not the universal jar.
 */
public final class FiberApiSetup {
    private static final String NEOFORGE_MAVEN = "https://maven.neoforged.net/releases/";
    private static final String FABRIC_MAVEN = "https://maven.fabricmc.net/";
    private static final String FABRIC_LOADER_VERSION = "0.16.10";

    private record NeoVersions(String neoforge, String loader, String bus, String coremods,
                               String modlauncher, String mixin, String typetools,
                               String mergetool, String nightconfig, String mavenArtifact) {}

    private static final Map<String, NeoVersions> NEO_MAPPINGS = Map.of(
            "1.21.1", new NeoVersions("21.1.264", "4.0.45", "8.0.5", "7.0.3", "11.0.5",
                    "0.16.4+mixin.0.8.7", "0.6.3", "2.0.0", "3.8.3", "3.8.5")
    );

    private FiberApiSetup() {}

    /** Populates {@code <root>/fabric} and {@code <root>/neoforge} once. */
    public static void prepare(Path root, String gameVersion, CarbonLogger logger) {
        prepareFabric(root, gameVersion, logger);
        prepareNeoForge(root, gameVersion, logger);
    }

    private static void prepareFabric(Path root, String gameVersion, CarbonLogger logger) {
        Path directory = root.resolve("fabric");
        try {
            ModrinthClient client = new ModrinthClient();
            List<ModrinthModels.Version> versions = client.versions("fabric-api", gameVersion, "fabric");
            ModrinthModels.Version chosen = versions.stream().findFirst().orElse(null);
            if (chosen == null) {
                logger.warn("No Fabric API found for " + gameVersion + "; Fabric mods may fail to load");
                return;
            }
            ModrinthModels.File apiFile = chosen.files().stream()
                    .filter(file -> file.filename().endsWith(".jar")
                            && !file.filename().contains("-sources")
                            && !file.filename().contains("-dev"))
                    .findFirst().orElse(null);
            if (apiFile == null) {
                logger.warn("Fabric API " + chosen.name() + " has no jar file");
                return;
            }
            Path target = directory.resolve(safeName(apiFile.filename()));
            if (!Files.isRegularFile(target) || Files.size(target) == 0) {
                logger.info("Downloading Fabric API " + chosen.versionNumber() + " for " + gameVersion);
                client.download(apiFile, directory);
            }
            download(client, directory,
                    FABRIC_MAVEN + "net/fabricmc/fabric-loader/" + FABRIC_LOADER_VERSION
                            + "/fabric-loader-" + FABRIC_LOADER_VERSION + ".jar",
                    "fabric-loader.jar", logger, "Fabric Loader");
            extractNestedJars(target, directory, logger, "Fabric API");
        } catch (Exception e) {
            logger.warn("Could not provision Fabric API: " + e.getMessage());
        }
    }

    private static void prepareNeoForge(Path root, String gameVersion, CarbonLogger logger) {
        NeoVersions versions = NEO_MAPPINGS.get(gameVersion);
        if (versions == null) {
            logger.warn("No NeoForge API mapping for " + gameVersion
                    + "; NeoForge mods may fail to load");
            return;
        }
        Path directory = root.resolve("neoforge");
        try {
            ModrinthClient client = new ModrinthClient();
            download(client, directory,
                    NEOFORGE_MAVEN + "net/neoforged/neoforge/" + versions.neoforge()
                            + "/neoforge-" + versions.neoforge() + "-universal.jar",
                    "neoforge-universal.jar", logger, "NeoForge universal");
            download(client, directory,
                    NEOFORGE_MAVEN + "net/neoforged/fancymodloader/loader/" + versions.loader()
                            + "/loader-" + versions.loader() + ".jar",
                    "fml-loader.jar", logger, "FML loader");
            download(client, directory,
                    NEOFORGE_MAVEN + "net/neoforged/bus/" + versions.bus()
                            + "/bus-" + versions.bus() + ".jar",
                    "eventbus.jar", logger, "NeoForge event bus");
            download(client, directory,
                    NEOFORGE_MAVEN + "net/neoforged/coremods/" + versions.coremods()
                            + "/coremods-" + versions.coremods() + ".jar",
                    "coremods.jar", logger, "NeoForge coremods");
            download(client, directory,
                    NEOFORGE_MAVEN + "cpw/mods/modlauncher/" + versions.modlauncher()
                            + "/modlauncher-" + versions.modlauncher() + ".jar",
                    "modlauncher.jar", logger, "ModLauncher");
            download(client, directory,
                    NEOFORGE_MAVEN + "net/fabricmc/sponge-mixin/" + versions.mixin()
                            + "/sponge-mixin-" + versions.mixin() + ".jar",
                    "sponge-mixin.jar", logger, "Mixin");
            download(client, directory,
                    NEOFORGE_MAVEN + "net/jodah/typetools/" + versions.typetools()
                            + "/typetools-" + versions.typetools() + ".jar",
                    "typetools.jar", logger, "TypeTools");
            download(client, directory,
                    NEOFORGE_MAVEN + "net/neoforged/mergetool/" + versions.mergetool()
                            + "/mergetool-" + versions.mergetool() + "-api.jar",
                    "mergetool-api.jar", logger, "DistMarker API");
            download(client, directory,
                    NEOFORGE_MAVEN + "com/electronwill/night-config/core/" + versions.nightconfig()
                            + "/core-" + versions.nightconfig() + ".jar",
                    "night-config-core.jar", logger, "NightConfig core");
            download(client, directory,
                    NEOFORGE_MAVEN + "com/electronwill/night-config/toml/" + versions.nightconfig()
                            + "/toml-" + versions.nightconfig() + ".jar",
                    "night-config-toml.jar", logger, "NightConfig TOML");
            download(client, directory,
                    NEOFORGE_MAVEN + "org/apache/maven/maven-artifact/" + versions.mavenArtifact()
                            + "/maven-artifact-" + versions.mavenArtifact() + ".jar",
                    "maven-artifact.jar", logger, "Maven artifact model");
            for (Path jar : listJars(directory)) extractNestedJars(jar, directory, logger, "NeoForge");
        } catch (Exception e) {
            logger.warn("Could not provision NeoForge API: " + e.getMessage());
        }
    }

    private static void download(ModrinthClient client, Path directory, String url,
                                 String filename, CarbonLogger logger, String label) throws Exception {
        Path target = directory.resolve(filename);
        if (Files.isRegularFile(target) && Files.size(target) > 0) return;
        logger.info("Downloading " + label);
        client.downloadUrl(url, directory, filename);
    }

    /** Fabric API is a jar-in-jar container; its modules must be real files on the classpath. */
    private static void extractNestedJars(Path outer, Path directory, CarbonLogger logger, String label) {
        if (outer == null || !Files.isRegularFile(outer)) return;
        try (ZipFile zip = new ZipFile(outer.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!entry.isDirectory() && name.startsWith("META-INF/jars/") && name.endsWith(".jar")) {
                    Path target = directory.resolve("nested-" + safeName(name.substring(name.lastIndexOf('/') + 1)));
                    if (Files.isRegularFile(target) && Files.size(target) > 0) continue;
                    try (InputStream in = zip.getInputStream(entry)) {
                        Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                        logger.info("Unpacked " + label + " module " + target.getFileName());
                    }
                }
            }
        } catch (IOException e) {
            logger.warn("Could not unpack nested jars from " + outer.getFileName() + ": " + e.getMessage());
        }
    }

    private static List<Path> listJars(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return List.of();
        try (var stream = Files.list(directory)) {
            return stream.filter(path -> path.toString().endsWith(".jar")).sorted().toList();
        }
    }

    private static String safeName(String name) {
        // Keep in sync with ModrinthClient.safeName so the downloaded file is
        // found on the next launch and its nested modules are unpacked.
        String cleaned = name == null ? "download.jar" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.endsWith(".jar") ? cleaned : cleaned + ".jar";
    }
}
