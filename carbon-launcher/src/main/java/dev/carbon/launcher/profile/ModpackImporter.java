package dev.carbon.launcher.profile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Imports a downloaded modpack into one server profile.
 *
 * <p>Modrinth {@code .mrpack} files carry direct CDN URLs, so they can be
 * installed automatically. CurseForge pack archives normally only contain
 * project/file IDs; those IDs cannot be resolved without a CurseForge API key,
 * so only their overrides and any bundled jars are copied. This limitation is
 * reported instead of silently producing a half-working pack.</p>
 */
public final class ModpackImporter {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final String[] OVERRIDE_ROOTS = {
            "overrides/", "client-overrides/", "config/", "defaultconfigs/",
            "kubejs/", "resourcepacks/", "shaderpacks/"
    };

    public record Result(int downloaded, int copied, int listed, String note) {}

    private ModpackImporter() {}

    public static Result importPack(Path packFile, Path gameDir, Path modsDir,
                                    Consumer<String> status) throws Exception {
        Files.createDirectories(gameDir);
        Files.createDirectories(modsDir);
        String lower = packFile.getFileName().toString().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jar")) {
            Files.copy(packFile, modsDir.resolve(packFile.getFileName()),
                    StandardCopyOption.REPLACE_EXISTING);
            return new Result(0, 1, 0, "Copied one mod jar into the profile.");
        }
        if (!lower.endsWith(".zip") && !lower.endsWith(".mrpack")) {
            throw new IOException("Choose a .mrpack, .zip or .jar file.");
        }

        try (ZipFile zip = new ZipFile(packFile.toFile())) {
            ZipEntry index = zip.getEntry("modrinth.index.json");
            if (index != null) {
                return importModrinth(zip, index, gameDir, modsDir, status);
            }
            ZipEntry manifest = zip.getEntry("manifest.json");
            if (manifest != null) {
                return importCurseForge(zip, manifest, gameDir, modsDir, status);
            }
            return importPlainZip(zip, gameDir, modsDir, status);
        }
    }

    private static Result importModrinth(ZipFile zip, ZipEntry indexEntry, Path gameDir,
                                         Path modsDir, Consumer<String> status) throws Exception {
        JsonObject index = JsonParser.parseString(read(zip, indexEntry)).getAsJsonObject();
        JsonArray files = index.getAsJsonArray("files");
        int downloaded = 0;
        int skipped = 0;
        List<String> failures = new ArrayList<>();
        if (files != null) {
            for (JsonElement element : files) {
                JsonObject file = element.getAsJsonObject();
                String path = string(file, "path");
                if (path == null || path.isBlank()) continue;
                JsonObject env = file.getAsJsonObject("env");
                if (env != null && "unsupported".equalsIgnoreCase(string(env, "client"))) {
                    skipped++;
                    continue;
                }
                JsonArray downloads = file.getAsJsonArray("downloads");
                if (downloads == null || downloads.isEmpty()) {
                    failures.add(path + " (no download URL)");
                    continue;
                }
                Path target = safeTarget(gameDir, modsDir, path);
                if (Files.isRegularFile(target) && Files.size(target) > 0) {
                    continue;
                }
                status.accept("Downloading " + target.getFileName());
                try {
                    download(downloads.get(0).getAsString(), target);
                    downloaded++;
                } catch (Exception failure) {
                    failures.add(path + " (" + rootMessage(failure) + ")");
                }
            }
        }

        int copied = copyOverrides(zip, gameDir, status);
        String note = "Modrinth pack imported: " + downloaded + " files downloaded, "
                + copied + " override files copied"
                + (skipped > 0 ? ", " + skipped + " client-unsupported files skipped" : "") + ".";
        if (!failures.isEmpty()) {
            note += " " + failures.size() + " file(s) failed: " + String.join(", ",
                    failures.subList(0, Math.min(5, failures.size())));
        }
        return new Result(downloaded, copied, failures.size(), note);
    }

    private static Result importCurseForge(ZipFile zip, ZipEntry manifestEntry, Path gameDir,
                                           Path modsDir, Consumer<String> status) throws Exception {
        JsonObject manifest = JsonParser.parseString(read(zip, manifestEntry)).getAsJsonObject();
        int listed = 0;
        JsonArray files = manifest.getAsJsonArray("files");
        if (files != null) listed = files.size();
        int copied = copyOverrides(zip, gameDir, status);
        int bundled = copyBundledJars(zip, modsDir, status);
        String name = string(manifest, "name");
        String note = "CurseForge pack" + (name == null ? "" : " \"" + name + "\"")
                + " lists " + listed + " mods by project ID. Carbon copied " + copied
                + " override files and " + bundled + " bundled jars. CurseForge does not allow"
                + " project-ID downloads without an API key, so copy the pack's mods folder into"
                + " this profile (Open mods) once.";
        return new Result(bundled, copied + bundled, listed, note);
    }

    private static Result importPlainZip(ZipFile zip, Path gameDir, Path modsDir,
                                         Consumer<String> status) throws Exception {
        int copied = copyOverrides(zip, gameDir, status);
        int bundled = copyBundledJars(zip, modsDir, status);
        return new Result(bundled, copied + bundled, 0,
                "Imported " + bundled + " mod jars and " + copied + " config/override files.");
    }

    private static int copyBundledJars(ZipFile zip, Path modsDir, Consumer<String> status)
            throws IOException {
        int copied = 0;
        for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
            String name = entry.getName();
            if (entry.isDirectory() || !name.toLowerCase(Locale.ROOT).endsWith(".jar")) continue;
            if (name.contains("/")) {
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.startsWith("mods/")) continue;
            }
            Path target = modsDir.resolve(Path.of(name).getFileName().toString());
            status.accept("Copying " + target.getFileName());
            try (InputStream input = zip.getInputStream(entry)) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
            copied++;
        }
        return copied;
    }

    private static int copyOverrides(ZipFile zip, Path gameDir, Consumer<String> status)
            throws IOException {
        int copied = 0;
        for (ZipEntry entry : java.util.Collections.list(zip.entries())) {
            if (entry.isDirectory()) continue;
            String name = entry.getName().replace('\\', '/');
            String relative = null;
            for (String root : OVERRIDE_ROOTS) {
                if (name.startsWith(root)) {
                    relative = name.substring(root.length());
                    break;
                }
            }
            if (relative == null || relative.isBlank()) continue;
            Path target = safeTarget(gameDir, gameDir.resolve("mods"), relative);
            Files.createDirectories(target.getParent());
            status.accept("Extracting " + target.getFileName());
            try (InputStream input = zip.getInputStream(entry)) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
            copied++;
        }
        return copied;
    }

    private static Path safeTarget(Path gameDir, Path modsDir, String relative) throws IOException {
        Path base = relative.replace('\\', '/').startsWith("mods/") ? modsDir : gameDir;
        String stripped = relative.replace('\\', '/').startsWith("mods/")
                ? relative.replace('\\', '/').substring("mods/".length()) : relative;
        Path target = base.resolve(stripped).normalize();
        if (!target.startsWith(gameDir.normalize()) && !target.startsWith(modsDir.normalize())) {
            throw new IOException("Pack file escapes the profile folder: " + relative);
        }
        return target;
    }

    private static void download(String url, Path target) throws Exception {
        Files.createDirectories(target.getParent());
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", "Carbon-Launcher/0.1")
                .GET()
                .build();
        HttpResponse<Path> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofFile(target,
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                        java.nio.file.StandardOpenOption.WRITE));
        if (response.statusCode() / 100 != 2) {
            Files.deleteIfExists(target);
            throw new IOException("HTTP " + response.statusCode() + " for " + url);
        }
    }

    private static String read(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream input = zip.getInputStream(entry)) {
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
