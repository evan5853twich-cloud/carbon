package dev.carbon.launcher.profile.modsync;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Small, dependency-free Modrinth v2 client used by the server mod installer. */
public final class ModrinthService {
    private static final String BASE = "https://api.modrinth.com/v2";
    private static final String USER_AGENT = "Carbon/1.0 (server mod sync; +https://github.com/carbon-loader)";

    public record Project(String id, String slug, String title, String description, int downloads) {}

    public record FileInfo(String filename, String url, long size, String sha1, boolean primary) {}

    public record Dependency(String projectId, String versionId, String type) {}

    public record Version(String id, String projectId, String name, String number, String type,
                          String datePublished, List<String> gameVersions, List<String> loaders,
                          List<FileInfo> files, List<Dependency> dependencies) {}

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final Map<String, Optional<Project>> projectCache = new LinkedHashMap<>();
    private final Map<String, List<Version>> versionCache = new LinkedHashMap<>();
    private final Map<String, Optional<Version>> exactVersionCache = new LinkedHashMap<>();

    public Optional<Project> project(String idOrSlug) {
        if (idOrSlug == null || idOrSlug.isBlank()) return Optional.empty();
        String key = idOrSlug.toLowerCase(Locale.ROOT);
        if (projectCache.containsKey(key)) return projectCache.get(key);
        Optional<Project> result = Optional.empty();
        try {
            JsonObject json = getJson(BASE + "/project/" + encodePath(idOrSlug));
            if (json != null) {
                result = Optional.of(new Project(
                        string(json, "id"), string(json, "slug"), string(json, "title"),
                        string(json, "description"), integer(json, "downloads")));
            }
        } catch (Exception ignored) {
            // A missing project is an ordinary resolution miss, not a fatal error.
        }
        projectCache.put(key, result);
        return result;
    }

    /** Search projects restricted to a Minecraft version and loader when possible. */
    public List<Project> search(String query, String gameVersion, String loader, int limit) {
        if (query == null || query.isBlank()) return List.of();
        int capped = Math.max(1, Math.min(20, limit));
        List<Project> result = searchWithFacets(query, gameVersion, loader, capped);
        if (result.isEmpty() && gameVersion != null && loader != null) {
            // Some projects do not tag loader facets consistently. Retry with the
            // version only; version filtering still happens when files are read.
            result = searchWithFacets(query, gameVersion, null, capped);
        }
        return result;
    }

    private List<Project> searchWithFacets(String query, String gameVersion, String loader, int limit) {
        StringBuilder facets = new StringBuilder("[[\"project_type:mod\"]");
        if (gameVersion != null && !gameVersion.isBlank()) {
            facets.append(",[\"versions:").append(gameVersion).append("\"]");
        }
        if (loader != null && !loader.isBlank()) {
            facets.append(",[\"categories:").append(loader).append("\"]");
        }
        facets.append("]");
        String url = BASE + "/search?query=" + encode(query)
                + "&facets=" + encode(facets.toString())
                + "&limit=" + limit + "&index=relevance";
        try {
            JsonObject json = getJson(url);
            if (json == null || !json.has("hits") || !json.get("hits").isJsonArray()) return List.of();
            List<Project> projects = new ArrayList<>();
            for (JsonElement element : json.getAsJsonArray("hits")) {
                if (!element.isJsonObject()) continue;
                JsonObject hit = element.getAsJsonObject();
                if (!"mod".equals(string(hit, "project_type"))) continue;
                projects.add(new Project(
                        string(hit, "project_id"), string(hit, "slug"), string(hit, "title"),
                        string(hit, "description"), integer(hit, "downloads")));
            }
            return projects;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /** Newest compatible versions first. */
    public List<Version> versions(String projectId, String gameVersion, String loader) {
        if (projectId == null || projectId.isBlank()) return List.of();
        String key = projectId + "|" + gameVersion + "|" + loader;
        List<Version> cached = versionCache.get(key);
        if (cached != null) return cached;
        List<Version> result = new ArrayList<>();
        try {
            JsonArray array = getArray(BASE + "/project/" + encodePath(projectId) + "/version");
            if (array != null) {
                for (JsonElement element : array) {
                    if (!element.isJsonObject()) continue;
                    Version version = parseVersion(element.getAsJsonObject());
                    if (gameVersion != null && !gameVersion.isBlank()
                            && !version.gameVersions().contains(gameVersion)) continue;
                    if (loader != null && !loader.isBlank()
                            && version.loaders().stream().noneMatch(value -> value.equalsIgnoreCase(loader))) {
                        continue;
                    }
                    result.add(version);
                }
            }
        } catch (Exception ignored) {
            // Caller reports the project as unresolved.
        }
        result.sort(Comparator.comparing(Version::datePublished,
                Comparator.nullsLast(Comparator.reverseOrder())));
        versionCache.put(key, result);
        return result;
    }

    public Optional<Version> version(String versionId) {
        if (versionId == null || versionId.isBlank()) return Optional.empty();
        if (exactVersionCache.containsKey(versionId)) return exactVersionCache.get(versionId);
        Optional<Version> result = Optional.empty();
        try {
            JsonObject json = getJson(BASE + "/version/" + encodePath(versionId));
            if (json != null) result = Optional.of(parseVersion(json));
        } catch (Exception ignored) {
            // Treated as a missing dependency version.
        }
        exactVersionCache.put(versionId, result);
        return result;
    }

    public FileInfo primaryFile(Version version) {
        if (version == null || version.files().isEmpty()) return null;
        for (FileInfo file : version.files()) {
            if (file.primary() && isUsableJar(file)) return file;
        }
        for (FileInfo file : version.files()) {
            if (isUsableJar(file)) return file;
        }
        return null;
    }

    private static boolean isUsableJar(FileInfo file) {
        if (file == null || file.url() == null || file.url().isBlank()) return false;
        String name = file.filename() == null ? "" : file.filename().toLowerCase(Locale.ROOT);
        return name.endsWith(".jar")
                && !name.contains("-sources")
                && !name.contains("-javadoc")
                && !name.contains("-dev.");
    }

    /** Downloads and verifies a file, reusing a complete cached copy when possible. */
    public Path download(FileInfo file, Path directory) throws IOException, InterruptedException {
        if (file == null || file.url() == null || file.url().isBlank()) {
            throw new IOException("Version has no downloadable file");
        }
        Files.createDirectories(directory);
        Path target = directory.resolve(safeName(file.filename()));
        if (Files.isRegularFile(target) && (file.size() <= 0 || Files.size(target) == file.size())) {
            if (file.sha1() == null || file.sha1().isBlank()
                    || sha1(target).equalsIgnoreCase(file.sha1())) {
                return target;
            }
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(file.url()))
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofMinutes(10))
                .GET()
                .build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() / 100 != 2) {
            try (InputStream ignored = response.body()) {
                // Close the error body before reporting.
            }
            throw new IOException("Download failed with HTTP " + response.statusCode()
                    + " for " + file.filename());
        }

        Path temporary = directory.resolve(safeName(file.filename()) + ".part");
        MessageDigest digest = sha1Digest();
        long copied = 0;
        try (InputStream input = new DigestInputStream(response.body(), digest)) {
            Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
            copied = Files.size(temporary);
        } catch (Exception failure) {
            Files.deleteIfExists(temporary);
            throw failure;
        }
        String actualSha1 = hex(digest.digest());
        if (file.sha1() != null && !file.sha1().isBlank()
                && !actualSha1.equalsIgnoreCase(file.sha1())) {
            Files.deleteIfExists(temporary);
            throw new IOException("Checksum mismatch for " + file.filename());
        }
        if (file.size() > 0 && copied != file.size()) {
            Files.deleteIfExists(temporary);
            throw new IOException("Size mismatch for " + file.filename());
        }
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFailure) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    private Version parseVersion(JsonObject item) {
        List<FileInfo> files = new ArrayList<>();
        if (item.has("files") && item.get("files").isJsonArray()) {
            for (JsonElement element : item.getAsJsonArray("files")) {
                if (!element.isJsonObject()) continue;
                JsonObject file = element.getAsJsonObject();
                files.add(new FileInfo(
                        string(file, "filename"), string(file, "url"), longValue(file, "size"),
                        string(file, "sha1"), bool(file, "primary")));
            }
        }
        List<Dependency> dependencies = new ArrayList<>();
        if (item.has("dependencies") && item.get("dependencies").isJsonArray()) {
            for (JsonElement element : item.getAsJsonArray("dependencies")) {
                if (!element.isJsonObject()) continue;
                JsonObject dependency = element.getAsJsonObject();
                dependencies.add(new Dependency(
                        string(dependency, "project_id"), string(dependency, "version_id"),
                        string(dependency, "dependency_type")));
            }
        }
        return new Version(
                string(item, "id"), string(item, "project_id"), string(item, "name"),
                string(item, "version_number"), string(item, "version_type"),
                string(item, "date_published"), strings(item, "game_versions"),
                strings(item, "loaders"), files, dependencies);
    }

    private JsonObject getJson(String url) throws IOException, InterruptedException {
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status / 100 == 2) {
                JsonElement parsed = JsonParser.parseString(response.body());
                return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
            }
            if (status == 404) return null;
            if (status != 429 && status < 500) {
                throw new IOException("Modrinth returned HTTP " + status + " for " + url);
            }
            if (attempt < 3) Thread.sleep(750L * attempt);
        }
        throw new IOException("Modrinth request failed after retries: " + url);
    }

    private JsonArray getArray(String url) throws IOException, InterruptedException {
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status / 100 == 2) {
                JsonElement parsed = JsonParser.parseString(response.body());
                return parsed.isJsonArray() ? parsed.getAsJsonArray() : new JsonArray();
            }
            if (status == 404) return null;
            if (status != 429 && status < 500) {
                throw new IOException("Modrinth returned HTTP " + status + " for " + url);
            }
            if (attempt < 3) Thread.sleep(750L * attempt);
        }
        throw new IOException("Modrinth request failed after retries: " + url);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String encodePath(String value) {
        return encode(value).replace("%2F", "/");
    }

    private static String safeName(String name) {
        String cleaned = name == null ? "download.jar" : name.replaceAll("[^A-Za-z0-9._+-]", "_");
        if (!cleaned.toLowerCase(Locale.ROOT).endsWith(".jar")) cleaned += ".jar";
        return cleaned;
    }

    private static MessageDigest sha1Digest() {
        try {
            return MessageDigest.getInstance("SHA-1");
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    private static String sha1(Path file) throws IOException {
        MessageDigest digest = sha1Digest();
        try (InputStream input = new DigestInputStream(Files.newInputStream(file), digest)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) builder.append("%02x".formatted(value & 0xFF));
        return builder.toString();
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static int integer(JsonObject object, String key) {
        try {
            JsonElement value = object == null ? null : object.get(key);
            return value == null || value.isJsonNull() ? 0 : value.getAsInt();
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static long longValue(JsonObject object, String key) {
        try {
            JsonElement value = object == null ? null : object.get(key);
            return value == null || value.isJsonNull() ? 0L : value.getAsLong();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static boolean bool(JsonObject object, String key) {
        try {
            JsonElement value = object == null ? null : object.get(key);
            return value != null && !value.isJsonNull() && value.getAsBoolean();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static List<String> strings(JsonObject object, String key) {
        List<String> result = new ArrayList<>();
        if (object.has(key) && object.get(key).isJsonArray()) {
            for (JsonElement element : object.getAsJsonArray(key)) {
                if (element.isJsonPrimitive()) result.add(element.getAsString());
            }
        }
        return result;
    }
}
