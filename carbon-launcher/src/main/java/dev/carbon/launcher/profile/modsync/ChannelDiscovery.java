package dev.carbon.launcher.profile.modsync;

import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.installer.MinecraftInstaller;
import dev.carbon.launcher.LaunchCommands;
import dev.carbon.launcher.profile.ServerProfile;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Performs the short "discovery join" that teaches Carbon every custom channel
 * a NeoForge server advertises.
 *
 * <p>A normal NeoForge client only reports the first handful of missing
 * channels before it disconnects. Carbon's own client completes the NeoForge
 * channel negotiation with Fiber and records the server's authoritative
 * {@code neoforge:network} payload. That payload contains the complete list,
 * so it is the only reliable source for automatic mod provisioning.</p>
 *
 * <p>The discovery client runs in its own folder with an empty mods directory,
 * so it cannot disturb the real profile's saves or configuration. It is closed
 * as soon as the channel cache has been written.</p>
 */
public final class ChannelDiscovery {
    private static final String LOG_MARKER = "Saved authoritative channel versions from neoforge:network";
    private static final String CACHE_FILE = "fiber-neoforge-channels.json";
    private static final Duration TIMEOUT = Duration.ofMinutes(3);

    private ChannelDiscovery() {}

    public static ChannelCatalog discover(ServerProfile profile, Path installRoot,
                                          MinecraftInstaller.Result game, MicrosoftAuth.Session session,
                                          Path sessionFile, int memoryMb, int width, int height,
                                          Consumer<String> status) throws Exception {
        Path profileDir = profile.profileDir(installRoot);
        Path discoveryDir = profileDir.resolve("discovery");
        Path gameDir = discoveryDir.resolve("game");
        Path modsDir = discoveryDir.resolve("mods");
        Path apiDir = discoveryDir.resolve("carbon-apis");
        Path bridgeDir = discoveryDir.resolve("bridge");
        Path log = discoveryDir.resolve("latest.log");
        Path cache = gameDir.resolve(CACHE_FILE);

        Files.createDirectories(gameDir);
        Files.createDirectories(modsDir);
        Files.createDirectories(discoveryDir);
        Files.deleteIfExists(cache);
        Files.deleteIfExists(log);

        // Leave only real user jars out of discovery. An empty directory keeps
        // startup fast and prevents a half-installed mod from aborting the join.
        clearDirectory(modsDir);

        List<String> command = LaunchCommands.vanilla(
                installRoot, game, profile.minecraftVersion, gameDir, modsDir, apiDir, bridgeDir,
                session, sessionFile, profile.address, Math.max(1024, Math.min(memoryMb, 2048)),
                Math.max(640, Math.min(width, 1280)), Math.max(480, Math.min(height, 720)));

        status.accept("Learning the server's mod channels (a short test join)…");
        Process process = new ProcessBuilder(command)
                .directory(gameDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
                .start();

        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT.toMillis());
        long lastStatus = System.nanoTime();
        boolean learned = false;
        try {
            while (System.nanoTime() < deadline) {
                if (Files.isRegularFile(cache) && Files.size(cache) > 0 && containsMarker(log)) {
                    learned = true;
                    break;
                }
                if (!process.isAlive()) {
                    // The client can exit immediately after writing the cache.
                    if (Files.isRegularFile(cache) && Files.size(cache) > 0
                            && containsMarker(log)) {
                        learned = true;
                    }
                    break;
                }
                if (System.nanoTime() - lastStatus > TimeUnit.SECONDS.toNanos(10)) {
                    lastStatus = System.nanoTime();
                    status.accept("Waiting for the server handshake…");
                }
                Thread.sleep(400L);
            }
        } finally {
            stop(process);
        }

        if (!learned) {
            String tail = tail(log, 24);
            throw new IOException("Carbon could not learn the server's mod channels."
                    + (tail.isBlank() ? "" : "\n\nLast log lines:\n" + tail)
                    + "\n\nLog: " + log);
        }

        ChannelCatalog catalog = ChannelCatalog.load(cache);
        if (catalog.isEmpty()) {
            throw new IOException("The discovery join finished but produced no channels. Log: " + log);
        }
        // Keep a copy next to the profile manifest so the join is auditable.
        Files.copy(cache, discoveryDir.resolve("discovered-channels.json"),
                StandardCopyOption.REPLACE_EXISTING);
        status.accept("Found " + catalog.namespaceCount() + " mod channels from "
                + catalog.channelCount() + " server channel entries.");
        return catalog;
    }

    private static boolean containsMarker(Path log) {
        if (log == null || !Files.isRegularFile(log)) return false;
        return tail(log, 200_000).contains(LOG_MARKER);
    }

    private static String tail(Path file, long bytes) {
        if (file == null || !Files.isRegularFile(file)) return "";
        try (RandomAccessFile input = new RandomAccessFile(file.toFile(), "r")) {
            long length = input.length();
            long start = Math.max(0, length - Math.max(1024, bytes));
            input.seek(start);
            byte[] buffer = new byte[(int) (length - start)];
            input.readFully(buffer);
            return new String(buffer, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "";
        }
    }

    private static String tail(Path file, int lines) {
        String text = tail(file, 200_000);
        if (text.isBlank()) return "";
        String[] split = text.split("\\R");
        int from = Math.max(0, split.length - lines);
        return String.join("\n", java.util.Arrays.copyOfRange(split, from, split.length));
    }

    private static void stop(Process process) {
        if (process == null) return;
        try {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
            if (!process.waitFor(4, TimeUnit.SECONDS)) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.waitFor(4, TimeUnit.SECONDS);
            }
        } catch (Exception ignored) {
            // A discovery process that refuses to stop must not block the game.
        }
    }

    private static void clearDirectory(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return;
        try (var entries = Files.list(directory)) {
            for (Path entry : entries.toList()) {
                if (Files.isDirectory(entry)) {
                    try (var nested = Files.walk(entry)) {
                        for (Path path : nested.sorted(java.util.Comparator.reverseOrder()).toList()) {
                            Files.deleteIfExists(path);
                        }
                    }
                } else {
                    Files.deleteIfExists(entry);
                }
            }
        }
    }
}
