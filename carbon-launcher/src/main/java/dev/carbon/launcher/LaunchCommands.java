package dev.carbon.launcher;

import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.installer.MinecraftInstaller;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Builds the command line for Carbon's own vanilla client. The same command is
 * used for normal vanilla play and for a short discovery join, where Fiber
 * learns every custom channel a modded server advertises.
 */
public final class LaunchCommands {
    private LaunchCommands() {}

    public static List<String> vanilla(Path installRoot, MinecraftInstaller.Result game, String version,
                                       Path gameDir, Path modsDir, Path apiDir, Path bridgeDir,
                                       MicrosoftAuth.Session session, Path sessionFile, String address,
                                       int memoryMb, int width, int height) throws IOException {
        Path root = installRoot.toAbsolutePath().normalize();
        Files.createDirectories(gameDir);
        Files.createDirectories(modsDir);

        List<String> command = new ArrayList<>();
        command.add(javaBinary());
        command.add("-Xmx" + Math.max(1024, memoryMb) + "M");
        command.add("-Dcarbon.app.dir=" + System.getProperty("carbon.app.dir", "."));
        command.add("-cp");
        command.add(carbonClasspath());
        command.add("dev.carbon.launcher.CarbonLauncher");
        command.add("--version");
        command.add(version);
        command.add("--game-jar");
        command.add(game.namedJar().toString());
        command.add("--classpath-file");
        command.add(game.classpathFile().toString());
        command.add("--mods");
        command.add(modsDir.toString());
        command.add("--api-dir");
        command.add(apiDir.toString());
        command.add("--bridge-dir");
        command.add(bridgeDir.toString());
        command.add("--login");
        command.add("--session-file");
        command.add(sessionFile.toString());
        command.add("--");
        command.add("--username");
        command.add(session == null || session.username() == null || session.username().isBlank()
                ? "CarbonPlayer" : session.username());
        command.add("--version");
        command.add(version);
        command.add("--gameDir");
        command.add(gameDir.toString());
        command.add("--assetsDir");
        command.add(root.resolve("assets").toString());
        command.add("--assetIndex");
        command.add(game.assetIndex());
        command.add("--uuid");
        command.add(session == null || session.dashedUuid() == null || session.dashedUuid().isBlank()
                ? "00000000-0000-0000-0000-000000000000" : session.dashedUuid());
        command.add("--accessToken");
        command.add(session == null || session.accessToken() == null || session.accessToken().isBlank()
                ? "0" : session.accessToken());
        command.add("--userType");
        command.add(session == null ? "legacy" : "msa");
        command.add("--versionType");
        command.add("release");
        if (address != null && !address.isBlank()) {
            command.add("--quickPlayMultiplayer");
            command.add(address);
        }
        command.add("--width");
        command.add(String.valueOf(Math.max(640, width)));
        command.add("--height");
        command.add(String.valueOf(Math.max(480, height)));
        return command;
    }

    public static String javaBinary() {
        String home = System.getProperty("carbon.java.home", System.getProperty("java.home", ""));
        String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? "java.exe" : "java";
        Path binary = Path.of(home, "bin", executable);
        return Files.isRegularFile(binary) ? binary.toAbsolutePath().toString() : executable;
    }

    public static String carbonClasspath() {
        // The wrapped Windows executable passes its absolute install directory
        // through -Dcarbon.app.dir=%EXEDIR%. java.class.path may contain a
        // relative "lib/*" entry that breaks once the child JVM starts in
        // Minecraft's run directory, so prefer the absolute app-dir jars.
        String appDir = System.getProperty("carbon.app.dir");
        if (appDir != null && !appDir.isBlank()) {
            Path lib = Path.of(appDir).toAbsolutePath().resolve("lib");
            try (var files = Files.list(lib)) {
                String fromAppDir = files.filter(path -> path.toString().endsWith(".jar"))
                        .map(path -> path.toAbsolutePath().normalize().toString())
                        .sorted()
                        .reduce((a, b) -> a + File.pathSeparator + b)
                        .orElse("");
                if (!fromAppDir.isBlank()) return fromAppDir;
            } catch (IOException ignored) {
                // Fall through to the current JVM classpath.
            }
        }
        return System.getProperty("java.class.path", "");
    }
}
