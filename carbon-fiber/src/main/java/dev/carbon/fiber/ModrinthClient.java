package dev.carbon.fiber;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Minimal Modrinth v2 client: search, resolve versions, download jars. */
public final class ModrinthClient {
    private static final String BASE = "https://api.modrinth.com/v2";
    private static final String USER_AGENT = "Carbon-Fiber/0.1 (+https://github.com/carbon-loader)";

    private final Gson gson = new Gson();
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public List<ModrinthModels.Project> search(String query, String gameVersion, int limit) {
        String url = BASE + "/search?query=" + encode(query)
                + "&game_versions=" + encode("[\"" + gameVersion + "\"]")
                + "&limit=" + limit;
        try {
            JsonObject json = get(url).getAsJsonObject();
            JsonArray hits = json.getAsJsonArray("hits");
            List<ModrinthModels.Project> result = new ArrayList<>();
            for (var hit : hits) {
                JsonObject item = hit.getAsJsonObject();
                result.add(new ModrinthModels.Project(
                        str(item, "slug"),
                        str(item, "title"),
                        str(item, "description"),
                        str(item, "project_id"),
                        str(item, "project_type"),
                        item.has("downloads") ? item.get("downloads").getAsInt() : 0
                ));
            }
            return result;
        } catch (Exception e) {
            throw new IllegalStateException("Modrinth search failed", e);
        }
    }

    /** Fetches a project by slug or id; useful for resolving a server's mod id. */
    public ModrinthModels.Project project(String projectId) {
        try {
            JsonObject item = get(BASE + "/project/" + encodePath(projectId)).getAsJsonObject();
            return new ModrinthModels.Project(str(item, "slug"), str(item, "title"),
                    str(item, "description"), str(item, "id"),
                    str(item, "project_type"),
                    item.has("downloads") ? item.get("downloads").getAsInt() : 0);
        } catch (Exception e) {
            throw new IllegalStateException("Modrinth project lookup failed for " + projectId, e);
        }
    }

    /** Returns versions compatible with a game version and (when set) a loader. */
    public List<ModrinthModels.Version> versions(String projectId, String gameVersion, String loader) {
        List<ModrinthModels.Version> all = versions(projectId, gameVersion);
        if (loader == null || loader.isBlank()) return all;
        return all.stream()
                .filter(version -> version.loaders().stream()
                        .anyMatch(candidate -> candidate.equalsIgnoreCase(loader)
                                || candidate.equalsIgnoreCase("modloader")))
                .toList();
    }

    public List<ModrinthModels.Version> versions(String projectId, String gameVersion) {
        String url = BASE + "/project/" + encodePath(projectId)
                + "/version?game_versions=" + encode("[\"" + gameVersion + "\"]");
        try {
            JsonArray array = get(url).getAsJsonArray();
            List<ModrinthModels.Version> result = new ArrayList<>();
            for (var element : array) {
                JsonObject item = element.getAsJsonObject();
                List<ModrinthModels.File> files = new ArrayList<>();
                if (item.has("files")) {
                    for (var fileElement : item.getAsJsonArray("files")) {
                        JsonObject file = fileElement.getAsJsonObject();
                        files.add(new ModrinthModels.File(str(file, "filename"), str(file, "url"),
                                file.has("size") ? file.get("size").getAsLong() : 0,
                                str(file, "sha1")));
                    }
                }
                List<ModrinthModels.Dependency> dependencies = new ArrayList<>();
                if (item.has("dependencies") && item.get("dependencies").isJsonArray()) {
                    for (var dependencyElement : item.getAsJsonArray("dependencies")) {
                        JsonObject dependency = dependencyElement.getAsJsonObject();
                        dependencies.add(new ModrinthModels.Dependency(
                                str(dependency, "project_id"),
                                str(dependency, "version_id"),
                                str(dependency, "dependency_type")));
                    }
                }
                result.add(new ModrinthModels.Version(
                        str(item, "id"),
                        str(item, "project_id"),
                        str(item, "name"),
                        str(item, "version_number"),
                        str(item, "version_type"),
                        strings(item, "game_versions"),
                        strings(item, "loaders"),
                        files,
                        dependencies
                ));
            }
            return result;
        } catch (Exception e) {
            throw new IllegalStateException("Modrinth version lookup failed", e);
        }
    }

    /**
     * Downloads an arbitrary jar URL into {@code directory} under {@code filename}.
     * Used for loader API jars hosted outside Modrinth (NeoForge Maven).
     */
    public Path downloadUrl(String url, Path directory, String filename)
            throws IOException, InterruptedException {
        Files.createDirectories(directory);
        Path target = directory.resolve(safeName(filename));
        if (Files.isRegularFile(target) && Files.size(target) > 0) return target;
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() / 100 != 2) {
            throw new IOException("Download failed with HTTP " + response.statusCode() + " for " + url);
        }
        Path temporary = directory.resolve(safeName(filename) + ".part");
        Files.write(temporary, response.body());
        Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        return target;
    }

    public Path download(ModrinthModels.File file, Path directory) throws IOException, InterruptedException {
        return download(file, directory, true);
    }

    /**
     * Downloads to a temporary file and atomically moves it into place. SHA-1 is
     * verified when Modrinth supplies it, so a truncated or tampered download
     * never reaches the mods directory.
     */
    public Path download(ModrinthModels.File file, Path directory, boolean verify)
            throws IOException, InterruptedException {
        if (file.url() == null || file.url().isBlank()) {
            throw new IOException("Version has no downloadable file");
        }
        Files.createDirectories(directory);
        HttpRequest request = HttpRequest.newBuilder(URI.create(file.url()))
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() / 100 != 2) {
            throw new IOException("Download failed with HTTP " + response.statusCode());
        }
        if (verify && file.sha1() != null && !file.sha1().isBlank()
                && !sha1(response.body()).equalsIgnoreCase(file.sha1())) {
            throw new IOException("Checksum mismatch for " + file.filename());
        }
        if (file.size() > 0 && response.body().length != file.size()) {
            throw new IOException("Size mismatch for " + file.filename());
        }
        Path target = directory.resolve(safeName(file.filename()));
        Path temporary = directory.resolve(safeName(file.filename()) + ".part");
        Files.write(temporary, response.body());
        Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        return target;
    }

    private static String sha1(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-1").digest(bytes);
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte value : digest) builder.append("%02x".formatted(value & 0xFF));
            return builder.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private JsonElement get(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofSeconds(20))
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new IOException("Modrinth returned HTTP " + response.statusCode() + " for " + url);
        }
        return JsonParser.parseString(response.body());
    }

    private static String str(JsonObject json, String key) {
        var value = json.get(key);
        return value != null && !value.isJsonNull() ? value.getAsString() : "";
    }

    private static List<String> strings(JsonObject json, String key) {
        List<String> result = new ArrayList<>();
        if (json.has(key) && json.get(key).isJsonArray()) {
            for (var value : json.getAsJsonArray(key)) result.add(value.getAsString());
        }
        return result;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String encodePath(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String safeName(String name) {
        String cleaned = name == null ? "download.jar" : name.replaceAll("[^A-Za-z0-9._-]", "_");
        return cleaned.endsWith(".jar") ? cleaned : cleaned + ".jar";
    }
}
