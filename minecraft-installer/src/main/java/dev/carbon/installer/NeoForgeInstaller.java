package dev.carbon.installer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Installs a real NeoForge client into a Carbon game root.
 *
 * <p>Carbon's normal install is remapped to Mojang names, which NeoForge does
 * not use. This installer therefore prepares the standard vanilla files the
 * official NeoForge installer expects ({@code versions/<mc>/<mc>.json} and
 * {@code <mc>.jar}), runs the official installer with
 * {@code --installClient}, and verifies the patched client artifacts. The
 * launcher then starts NeoForge through {@code BootstrapLauncher}; nothing is
 * emulated.</p>
 */
public final class NeoForgeInstaller {
    private static final String MAVEN = "https://maven.neoforged.net/releases";

    public record Result(Path root, String versionId, String neoForgeVersion,
                         String minecraftVersion, Path versionJson, Path librariesDir) {}

    private final Path root;
    private final InstallProgress progress;

    public NeoForgeInstaller(Path root, InstallProgress progress) {
        this.root = root.toAbsolutePath().normalize();
        this.progress = progress == null ? InstallProgress.silent() : progress;
    }

    public static String installerUrl(String neoForgeVersion) {
        return MAVEN + "/net/neoforged/neoforge/" + neoForgeVersion
                + "/neoforge-" + neoForgeVersion + "-installer.jar";
    }

    public Result install(String neoForgeVersion, String minecraftVersion)
            throws IOException, InterruptedException {
        if (neoForgeVersion == null || neoForgeVersion.isBlank()) {
            throw new IOException("No NeoForge version specified.");
        }
        String neoVersion = neoForgeVersion.trim();
        String mcVersion = minecraftVersion == null || minecraftVersion.isBlank()
                ? "1.21.1" : minecraftVersion.trim();
        String versionId = "neoforge-" + neoVersion;

        Path versionJson = root.resolve("versions").resolve(versionId).resolve(versionId + ".json");
        Path clientJar = root.resolve("libraries").resolve("net").resolve("neoforged")
                .resolve("neoforge").resolve(neoVersion)
                .resolve("neoforge-" + neoVersion + "-client.jar");

        if (Files.isRegularFile(versionJson) && Files.isRegularFile(clientJar)) {
            progress.update("NeoForge " + neoVersion + " is already installed", 100);
            return new Result(root, versionId, neoVersion, mcVersion, versionJson,
                    root.resolve("libraries"));
        }

        progress.update("Preparing vanilla " + mcVersion + " files for NeoForge", 4);
        VanillaLayout.prepare(root, mcVersion);

        Path installers = Files.createDirectories(root.resolve("installers"));
        Path installer = installers.resolve("neoforge-" + neoVersion + "-installer.jar");
        if (!Files.isRegularFile(installer) || Files.size(installer) == 0) {
            progress.update("Downloading NeoForge " + neoVersion + " installer", 12);
            Downloads.download(installerUrl(neoVersion), installer, null, 0);
        }

        progress.update("Running NeoForge installer (this can take a few minutes)", 25);
        Path log = root.resolve("logs").resolve("neoforge-install-" + neoVersion + ".log");
        Files.createDirectories(log.getParent());
        List<String> command = List.of(
                javaBinary(),
                "-jar", installer.toAbsolutePath().toString(),
                "--installClient", root.toString());
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(root.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()));
        Process process = builder.start();
        int exit = process.waitFor();
        if (exit != 0) {
            throw new IOException("NeoForge installer failed (exit " + exit + "). Log: " + log);
        }

        progress.update("Verifying NeoForge client files", 90);
        if (!Files.isRegularFile(versionJson)) {
            throw new IOException("NeoForge installer finished but " + versionJson + " is missing.");
        }
        if (!Files.isRegularFile(clientJar)) {
            throw new IOException("NeoForge installer finished but the patched client jar is missing: "
                    + clientJar);
        }
        requireVanillaArtifacts(mcVersion);
        progress.update("NeoForge " + neoVersion + " ready", 100);
        return new Result(root, versionId, neoVersion, mcVersion, versionJson,
                root.resolve("libraries"));
    }

    private void requireVanillaArtifacts(String mcVersion) throws IOException {
        Path clientRoot = root.resolve("libraries").resolve("net").resolve("minecraft").resolve("client");
        List<Path> srg = new ArrayList<>();
        List<Path> extra = new ArrayList<>();
        if (Files.isDirectory(clientRoot)) {
            try (var versions = Files.list(clientRoot)) {
                for (Path directory : versions.filter(Files::isDirectory).toList()) {
                    try (var files = Files.list(directory)) {
                        files.filter(Files::isRegularFile).forEach(file -> {
                            String name = file.getFileName().toString();
                            if (name.startsWith("client-" + mcVersion + "-") && name.endsWith("-srg.jar")) {
                                srg.add(file);
                            }
                            if (name.startsWith("client-" + mcVersion + "-") && name.endsWith("-extra.jar")) {
                                extra.add(file);
                            }
                        });
                    }
                }
            }
        }
        if (srg.isEmpty() || extra.isEmpty()) {
            throw new IOException("NeoForge installer did not produce the Minecraft srg/extra jars "
                    + "for " + mcVersion + ". Delete " + root.resolve("libraries")
                    + "\\net\\minecraft\\client and try again.");
        }
    }

    private static String javaBinary() {
        String home = System.getProperty("carbon.java.home", System.getProperty("java.home", ""));
        String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        Path binary = Path.of(home, "bin", executable);
        return Files.isRegularFile(binary) ? binary.toAbsolutePath().toString() : executable;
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

    /** Extracts the {@code --fml.neoFormVersion} value from an installed NeoForge profile. */
    public static String neoFormVersion(Path versionJson) throws IOException {
        JsonObject version = JsonParser.parseString(Files.readString(versionJson)).getAsJsonObject();
        JsonArray args = version.getAsJsonArray("arguments") == null ? null
                : version.getAsJsonObject("arguments").getAsJsonArray("game");
        if (args != null) {
            for (int i = 0; i + 1 < args.size(); i++) {
                if ("--fml.neoFormVersion".equals(args.get(i).getAsString())) {
                    return args.get(i + 1).getAsString();
                }
            }
        }
        return null;
    }
}
