package dev.carbon.installer;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Produces the standard vanilla layout ({@code versions/<mc>/<mc>.json} and
 * {@code <mc>.jar}) that third-party loader installers and launch code expect.
 * Carbon's own install uses a remapped named jar, so this layout is created on
 * demand without disturbing the existing files.
 */
final class VanillaLayout {
    private VanillaLayout() {}

    static void prepare(Path root, String mcVersion) throws IOException, InterruptedException {
        Path versionDir = Files.createDirectories(root.resolve("versions").resolve(mcVersion));
        Path standardJson = versionDir.resolve(mcVersion + ".json");
        Path carbonJson = versionDir.resolve("version.json");
        if (!Files.isRegularFile(standardJson)) {
            if (!Files.isRegularFile(carbonJson)) {
                throw new IOException("Minecraft " + mcVersion
                        + " is not installed yet. Install it before adding a modded profile.");
            }
            Files.copy(carbonJson, standardJson, StandardCopyOption.REPLACE_EXISTING);
        }

        JsonObject version = JsonParser.parseString(Files.readString(standardJson)).getAsJsonObject();
        Path clientJar = versionDir.resolve(mcVersion + ".jar");
        if (!Files.isRegularFile(clientJar) || Files.size(clientJar) == 0) {
            Path carbonClient = versionDir.resolve("client-obfuscated.jar");
            if (Files.isRegularFile(carbonClient) && Files.size(carbonClient) > 0) {
                Files.copy(carbonClient, clientJar, StandardCopyOption.REPLACE_EXISTING);
            } else {
                JsonObject downloads = version.getAsJsonObject("downloads");
                JsonObject client = downloads == null ? null : downloads.getAsJsonObject("client");
                if (client == null || !client.has("url")) {
                    throw new IOException("Cannot find the vanilla client jar for " + mcVersion
                            + ". Open Carbon's Play page once to repair the installation.");
                }
                Downloads.download(client.get("url").getAsString(), clientJar,
                        string(client, "sha1"), longValue(client, "size"));
            }
        }

        Path profiles = root.resolve("launcher_profiles.json");
        if (!Files.isRegularFile(profiles)) {
            Files.writeString(profiles,
                    "{\"profiles\":{},\"settings\":{\"enableSnapshots\":false},\"version\":3}\n",
                    StandardCharsets.UTF_8);
        }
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
}
