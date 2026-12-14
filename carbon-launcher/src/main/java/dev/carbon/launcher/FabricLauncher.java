package dev.carbon.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.launcher.profile.ServerProfile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Builds the command line for a real Fabric loader client. */
public final class FabricLauncher {
    private final Path root;
    private final ServerProfile profile;

    public FabricLauncher(Path root, ServerProfile profile) {
        this.root = root.toAbsolutePath().normalize();
        this.profile = profile;
    }

    public NeoForgeLauncher.Command build(MicrosoftAuth.Session session, int memoryMb,
                                          int width, int height) throws IOException {
        String versionId = profile.versionId();
        Path fabricJsonPath = root.resolve("versions").resolve(versionId).resolve(versionId + ".json");
        Path vanillaJsonPath = root.resolve("versions").resolve(profile.minecraftVersion)
                .resolve(profile.minecraftVersion + ".json");
        Path vanillaJar = root.resolve("versions").resolve(profile.minecraftVersion)
                .resolve(profile.minecraftVersion + ".jar");
        if (!Files.isRegularFile(fabricJsonPath)) {
            throw new IOException("Fabric " + profile.loaderVersion + " is not installed yet.");
        }
        if (!Files.isRegularFile(vanillaJsonPath) || !Files.isRegularFile(vanillaJar)) {
            throw new IOException("Minecraft " + profile.minecraftVersion + " is not installed yet.");
        }

        JsonObject fabricJson = JsonParser.parseString(Files.readString(fabricJsonPath)).getAsJsonObject();
        JsonObject vanillaJson = JsonParser.parseString(Files.readString(vanillaJsonPath)).getAsJsonObject();
        Path libraries = root.resolve("libraries");

        List<String> command = new ArrayList<>();
        command.add(javaBinary());
        command.add("-Xmx" + Math.max(1024, memoryMb) + "M");
        command.add("-Dcarbon.installDir=" + root);
        command.add("-Dcarbon.profile.id=" + profile.id);
        command.add("-Dcarbon.profile.address=" + profile.address);
        JsonObject arguments = fabricJson.getAsJsonObject("arguments");
        JsonArray jvm = arguments == null ? null : arguments.getAsJsonArray("jvm");
        if (jvm != null) {
            for (JsonElement element : jvm) {
                if (element.isJsonPrimitive()) command.add(element.getAsString());
            }
        }

        Set<Path> classpath = new LinkedHashSet<>();
        addLibraries(vanillaJson, libraries, classpath);
        addLibraries(fabricJson, libraries, classpath);
        classpath.add(vanillaJar.toAbsolutePath().normalize());
        command.add("-cp");
        command.add(classpath.stream().map(Path::toString)
                .reduce((a, b) -> a + File.pathSeparator + b).orElse(""));

        String mainClass = fabricJson.has("mainClass")
                ? fabricJson.get("mainClass").getAsString()
                : "net.fabricmc.loader.impl.launch.knot.KnotClient";
        command.add(mainClass);

        JsonObject assets = vanillaJson.getAsJsonObject("assetIndex");
        String assetIndex = assets == null || !assets.has("id")
                ? profile.minecraftVersion : assets.get("id").getAsString();
        Path gameDir = Files.createDirectories(profile.gameDir(root));
        Files.createDirectories(profile.modsDir(root));

        command.add("--username");
        command.add(session == null || session.username() == null || session.username().isBlank()
                ? "CarbonPlayer" : session.username());
        command.add("--version");
        command.add(versionId);
        command.add("--gameDir");
        command.add(gameDir.toString());
        command.add("--assetsDir");
        command.add(root.resolve("assets").toString());
        command.add("--assetIndex");
        command.add(assetIndex);
        command.add("--uuid");
        command.add(session == null || session.dashedUuid() == null || session.dashedUuid().isBlank()
                ? "00000000-0000-0000-0000-000000000000" : session.dashedUuid());
        command.add("--accessToken");
        command.add(session == null || session.accessToken() == null || session.accessToken().isBlank()
                ? "0" : session.accessToken());
        command.add("--clientId");
        command.add("0");
        command.add("--xuid");
        command.add(session == null || session.xuid() == null || session.xuid().isBlank()
                ? "0" : session.xuid());
        command.add("--userType");
        command.add(session == null ? "legacy" : "msa");
        command.add("--versionType");
        command.add("release");
        command.add("--width");
        command.add(String.valueOf(Math.max(640, width)));
        command.add("--height");
        command.add(String.valueOf(Math.max(480, height)));
        if (profile.address != null && !profile.address.isBlank()) {
            command.add("--quickPlayMultiplayer");
            command.add(profile.address);
        }

        Path log = root.resolve("logs").resolve(profile.id + "-latest.log");
        return new NeoForgeLauncher.Command(gameDir, log, command);
    }

    private static void addLibraries(JsonObject profileJson, Path libraries, Set<Path> classpath)
            throws IOException {
        JsonArray libs = profileJson.getAsJsonArray("libraries");
        if (libs == null) return;
        for (JsonElement element : libs) {
            JsonObject library = element.getAsJsonObject();
            if (!libraryAllowed(library) || wrongNativeArchitecture(library)) continue;
            String name = string(library, "name");
            if (name == null) continue;

            JsonObject downloads = library.getAsJsonObject("downloads");
            JsonObject artifact = downloads == null ? null : downloads.getAsJsonObject("artifact");
            Path target;
            if (artifact != null && artifact.has("path")) {
                target = libraries.resolve(artifact.get("path").getAsString());
            } else {
                target = libraries.resolve(mavenPath(name));
            }
            if (!Files.isRegularFile(target)) {
                throw new IOException("Missing Fabric library " + target
                        + ". Reinstall the Fabric profile.");
            }
            classpath.add(target.toAbsolutePath().normalize());
        }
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

    private static boolean libraryAllowed(JsonObject library) {
        JsonArray rules = library.getAsJsonArray("rules");
        if (rules == null) return true;
        boolean allowed = false;
        for (JsonElement element : rules) {
            JsonObject rule = element.getAsJsonObject();
            if (!ruleMatches(rule)) continue;
            allowed = "allow".equals(string(rule, "action"));
        }
        return allowed;
    }

    private static boolean ruleMatches(JsonObject rule) {
        JsonObject os = rule.getAsJsonObject("os");
        if (os == null) return true;
        String name = string(os, "name");
        if (name != null && !name.equals(currentOs())) return false;
        String arch = string(os, "arch");
        return arch == null || arch.equals(currentArch());
    }

    private static boolean wrongNativeArchitecture(JsonObject library) {
        String name = string(library, "name");
        if (name == null) return false;
        String arch = currentArch();
        if ("windows".equals(currentOs()) && "x86_64".equals(arch)) {
            return name.endsWith(":natives-windows-x86") || name.endsWith(":natives-windows-arm64");
        }
        if ("osx".equals(currentOs()) && "x86_64".equals(arch)) {
            return name.endsWith(":natives-macos-arm64");
        }
        return false;
    }

    private static String currentOs() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) return "windows";
        if (os.contains("mac")) return "osx";
        return "linux";
    }

    private static String currentArch() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        if (arch.contains("aarch64") || arch.contains("arm64")) return "arm64";
        if (arch.contains("64")) return "x86_64";
        return "x86";
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static String javaBinary() {
        String home = System.getProperty("carbon.java.home", System.getProperty("java.home", ""));
        String executable = currentOs().equals("windows") ? "java.exe" : "java";
        Path binary = Path.of(home, "bin", executable);
        return Files.isRegularFile(binary) ? binary.toAbsolutePath().toString() : executable;
    }
}
