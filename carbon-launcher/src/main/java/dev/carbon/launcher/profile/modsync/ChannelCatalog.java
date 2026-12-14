package dev.carbon.launcher.profile.modsync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.launcher.profile.ServerProfile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * The custom channel catalogue learned from one server.
 *
 * <p>NeoForge advertises every mod channel during CONFIGURATION. Carbon's Fiber
 * handshake records that list, and this class turns it into the set of mod
 * namespaces the client must provide. The full channel list is kept so a later
 * join can re-check mod coverage without another discovery run.</p>
 */
public final class ChannelCatalog {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String CACHE_FILE = "server-channels.json";

    /** Namespaces that belong to the protocol or to Carbon's own handshake. */
    private static final Set<String> INFRASTRUCTURE = Set.of(
            "minecraft", "neoforge", "forge", "fabric", "quilt", "c", "carbon",
            "badpackets", "framework"
    );

    public record Entry(String id, String protocol, String version, String flow, boolean optional) {}

    private final List<Entry> channels;

    private ChannelCatalog(List<Entry> channels) {
        this.channels = List.copyOf(channels);
    }

    public static ChannelCatalog empty() {
        return new ChannelCatalog(List.of());
    }

    public static ChannelCatalog of(Collection<Entry> channels) {
        return new ChannelCatalog(new ArrayList<>(channels));
    }

    public static ChannelCatalog load(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) return empty();
        JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
        if (!parsed.isJsonObject()) return empty();
        JsonObject root = parsed.getAsJsonObject();
        JsonArray array = root.has("channels") && root.get("channels").isJsonArray()
                ? root.getAsJsonArray("channels") : new JsonArray();
        List<Entry> entries = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String id = string(item, "id");
            if (id == null || id.isBlank() || !id.contains(":")) continue;
            entries.add(new Entry(
                    id,
                    stringOr(item, "protocol", "PLAY"),
                    stringOr(item, "version", ""),
                    stringOr(item, "flow", "NONE"),
                    !item.has("optional") || item.get("optional").getAsBoolean()
            ));
        }
        return new ChannelCatalog(entries);
    }

    public static Path cacheFile(ServerProfile profile, Path installRoot) {
        return profile.configDir(installRoot).resolve(CACHE_FILE);
    }

    public static boolean isFresh(Path file, Duration maxAge) {
        if (file == null || !Files.isRegularFile(file)) return false;
        try {
            Instant modified = Files.getLastModifiedTime(file).toInstant();
            return modified.plus(maxAge).isAfter(Instant.now());
        } catch (IOException ignored) {
            return false;
        }
    }

    /**
     * Adds channels reported by a real NeoForge mismatch screen. These entries
     * are deliberately optional and version-less; the next real join corrects
     * them if the server is stricter.
     */
    public static void mergeMissing(Path file, Collection<String> channelIds) throws IOException {
        if (channelIds == null || channelIds.isEmpty()) return;
        ChannelCatalog existing = load(file);
        JsonObject root = new JsonObject();
        JsonArray channels = new JsonArray();
        Set<String> seen = new LinkedHashSet<>();
        for (Entry entry : existing.channels) {
            JsonObject item = toJson(entry);
            channels.add(item);
            seen.add(entry.id() + "|" + entry.protocol());
        }
        for (String id : channelIds) {
            if (id == null || !id.contains(":")) continue;
            for (String protocol : List.of("CONFIGURATION", "PLAY")) {
                if (!seen.add(id + "|" + protocol)) continue;
                channels.add(toJson(new Entry(id, protocol, "", "NONE", true)));
            }
        }
        if (channels.isEmpty()) return;
        root.addProperty("savedAt", Instant.now().toString());
        root.add("channels", channels);
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        Files.writeString(file, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
    }

    public void save(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        JsonObject root = new JsonObject();
        root.addProperty("savedAt", Instant.now().toString());
        JsonArray array = new JsonArray();
        for (Entry entry : channels) array.add(toJson(entry));
        root.add("channels", array);
        Files.writeString(file, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
    }

    public List<Entry> entries() {
        return channels;
    }

    public int channelCount() {
        return channels.size();
    }

    public int namespaceCount() {
        return namespaces().size();
    }

    public boolean isEmpty() {
        return channels.isEmpty();
    }

    /** Mod namespaces the client is expected to provide, excluding protocol plumbing. */
    public Set<String> namespaces() {
        Set<String> result = new TreeSet<>();
        for (Entry entry : channels) {
            int colon = entry.id().indexOf(':');
            if (colon <= 0) continue;
            String namespace = entry.id().substring(0, colon).toLowerCase(Locale.ROOT);
            if (!namespace.matches("[a-z0-9_.-]+")) continue;
            if (INFRASTRUCTURE.contains(namespace)) continue;
            if (namespace.startsWith("carbon")) continue;
            result.add(namespace);
        }
        return result;
    }

    private static JsonObject toJson(Entry entry) {
        JsonObject item = new JsonObject();
        item.addProperty("id", entry.id());
        item.addProperty("protocol", entry.protocol());
        item.addProperty("version", entry.version());
        item.addProperty("flow", entry.flow());
        item.addProperty("optional", entry.optional());
        return item;
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    private static String stringOr(JsonObject object, String key, String fallback) {
        String value = string(object, key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
