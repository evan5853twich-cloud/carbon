package dev.carbon.fiber;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.core.ModuleHandle;
import dev.carbon.core.ModuleManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The built-in Modrinth store: browse, install, update and uninstall mods while
 * the game is running. Every install goes through {@link FiberEngine#addJar},
 * so the same version/dependency/safety gates apply as for a local jar.
 */
public final class FiberStore {
    public record Installed(String projectId, String moduleId, String name, String versionId,
                            String versionName, String fileName, String loader) {}

    public record StoreItem(String projectId, String title, String description, String versionId,
                            String versionName, String fileName, boolean installed) {}

    public record Receipt(String message, boolean restartRequired) {}

    public record Plan(List<String> install, List<String> remove, String reason) {
        public boolean isEmpty() { return install.isEmpty() && remove.isEmpty(); }
    }

    private static final String INDEX_FILE = "fiber-installed.json";
    private static final List<String> LOADER_PREFERENCE = List.of("neoforge", "fabric", "forge", "modloader");

    private final FiberEngine engine;
    private final ModuleManager manager;
    private final ModrinthClient modrinth;
    private final Path modsDirectory;
    private final Path indexPath;
    private final String gameVersion;
    private final Gson gson = new Gson();
    private final LinkedHashMap<String, Installed> installed = new LinkedHashMap<>();

    public FiberStore(FiberEngine engine, ModuleManager manager, ModrinthClient modrinth,
                        Path modsDirectory, String gameVersion) {
        this.engine = engine;
        this.manager = manager;
        this.modrinth = modrinth;
        this.modsDirectory = modsDirectory;
        this.gameVersion = gameVersion;
        this.indexPath = modsDirectory.resolve(INDEX_FILE);
        load();
    }

    public synchronized List<Installed> installed() {
        return List.copyOf(installed.values());
    }

    public synchronized List<StoreItem> search(String query) {
        List<StoreItem> items = new ArrayList<>();
        for (ModrinthModels.Project project : modrinth.search(query, gameVersion, 20)) {
            List<ModrinthModels.Version> versions = modrinth.versions(project.projectId(), gameVersion, null);
            ModrinthModels.Version newest = versions.stream().findFirst().orElse(null);
            String versionId = newest == null ? "" : newest.id();
            String versionName = newest == null ? "" : newest.versionNumber();
            String fileName = newest == null || newest.files().isEmpty() ? "" : newest.files().get(0).filename();
            items.add(new StoreItem(project.projectId(), project.title(), project.description(),
                    versionId, versionName, fileName, installed.containsKey(project.projectId())));
        }
        return items;
    }

    /** Downloads and live-injects a project, including its required libraries. */
    public synchronized Receipt install(String projectId) {
        return install(projectId, new LinkedHashSet<>());
    }

    private Receipt install(String projectId, Set<String> visiting) {
        if (!visiting.add(projectId)) {
            return new Receipt("Dependency loop while installing " + projectId, false);
        }
        try {
            List<ModrinthModels.Version> versions = modrinth.versions(projectId, gameVersion, null);
            if (versions.isEmpty()) return new Receipt("No version of " + projectId + " for " + gameVersion, false);
            ModrinthModels.Version chosen = preferLoader(versions);
            if (chosen.files().isEmpty()) return new Receipt("Version " + chosen.name() + " has no file", false);

            // Hotwire brings libraries along automatically. Modrinth versions
            // declare required dependencies by project id; optional and embedded
            // dependencies are deliberately left alone.
            for (ModrinthModels.Dependency dependency : chosen.dependencies()) {
                String dependencyId = dependency.projectId();
                if (!"required".equalsIgnoreCase(dependency.type())
                        || dependencyId == null || dependencyId.isBlank()
                        || dependencyId.equalsIgnoreCase(projectId)) continue;
                if (installed.containsKey(dependencyId)) continue;
                Receipt result = install(dependencyId, visiting);
                if (!result.message().startsWith("Installed")) {
                    return new Receipt("Dependency " + dependencyId + " failed: " + result.message(), false);
                }
            }

            ModrinthModels.File file = chosen.files().get(0);
            Path jar = modrinth.download(file, modsDirectory);
            FiberEngine.Result added = engine.addJar(jar);
            if (!added.ok()) {
                try { Files.deleteIfExists(jar); } catch (IOException ignored) {}
                return new Receipt("Install failed: " + added.message(), false);
            }

            ModuleMetadata metadata = manager.describeJar(jar).orElse(null);
            String moduleId = metadata == null ? projectId : metadata.id();
            String loader = metadata == null ? guessLoader(chosen) : metadata.sourceLoader().name();
            installed.put(projectId, new Installed(projectId, moduleId,
                    metadata == null ? projectId : metadata.name(), chosen.id(),
                    chosen.versionNumber(), jar.getFileName().toString(), loader));
            save();
            return new Receipt("Installed " + (metadata == null ? projectId : metadata.name())
                    + " " + chosen.versionNumber() + " — " + moduleId, added.restartRequired());
        } catch (Exception e) {
            return new Receipt("Install failed: " + root(e), false);
        } finally {
            visiting.remove(projectId);
        }
    }

    /** Removes a project from the running game and from the mods directory. */
    public synchronized Receipt uninstall(String projectId) {
        Installed record = installed.get(projectId);
        if (record == null) return new Receipt("Not installed by the store: " + projectId, false);
        boolean restart = false;
        ModuleHandle handle = manager.get(record.moduleId()).orElse(null);
        if (handle != null) {
            restart = !handle.metadata().hotSwappable() || !handle.instance().canDisableLive();
            manager.remove(record.moduleId());
        }
        try {
            Files.deleteIfExists(modsDirectory.resolve(record.fileName()));
        } catch (IOException e) {
            return new Receipt("Module unloaded but could not delete " + record.fileName() + ": " + e.getMessage(), true);
        }
        installed.remove(projectId);
        save();
        return new Receipt("Uninstalled " + record.name(), restart);
    }

    /** Installs the newest compatible version and removes the previous one. */
    public synchronized Receipt update(String projectId) {
        Installed current = installed.get(projectId);
        if (current == null) return new Receipt("Not installed by the store: " + projectId, false);
        try {
            List<ModrinthModels.Version> versions = modrinth.versions(projectId, gameVersion, null);
            ModrinthModels.Version newest = versions.stream().findFirst().orElse(null);
            if (newest == null) return new Receipt("No versions available for " + projectId, false);
            if (newest.id().equals(current.versionId()))
                return new Receipt(projectId + " is already up to date", false);
            if (newest.files().isEmpty()) return new Receipt("No downloadable file for " + newest.name(), false);

            String oldFile = current.fileName();
            Receipt added = install(projectId);
            if (!added.message().startsWith("Installed")) {
                return added;
            }
            if (!oldFile.equals(installed.get(projectId).fileName())) {
                manager.remove(current.moduleId());
                try { Files.deleteIfExists(modsDirectory.resolve(oldFile)); } catch (IOException ignored) {}
            }
            save();
            return new Receipt("Updated " + projectId + " to " + newest.versionNumber(), added.restartRequired());
        } catch (Exception e) {
            return new Receipt("Update failed: " + root(e), false);
        }
    }

    /**
     * Builds a reconciliation plan from a server's advertised mod list.
     * Removals are only proposed when the server actually published a list —
     * we never delete a mod based on MOTD text or a missing field.
     */
    public synchronized Plan plan(ServerModProbe.ServerInfo info) {
        List<String> add = new ArrayList<>();
        List<String> remove = new ArrayList<>();
        Map<String, Installed> byModule = new LinkedHashMap<>();
        installed.values().forEach(item -> byModule.put(item.moduleId().toLowerCase(), item));

        for (ServerModProbe.Mod mod : info.mods()) {
            boolean present = byModule.values().stream().anyMatch(item ->
                    item.projectId().equalsIgnoreCase(mod.id()) || item.moduleId().equalsIgnoreCase(mod.id()));
            if (!present) add.add(mod.id());
        }
        if (info.authoritative()) {
            for (Installed item : installed.values()) {
                boolean required = info.mods().stream().anyMatch(mod ->
                        mod.id().equalsIgnoreCase(item.projectId()) || mod.id().equalsIgnoreCase(item.moduleId()));
                if (!required) remove.add(item.projectId());
            }
        }
        String reason = info.authoritative()
                ? "Server published a mod list"
                : "Server did not publish a mod list; only missing mods can be added";
        return new Plan(add, remove, reason);
    }

    public synchronized Receipt apply(Plan plan) {
        List<String> done = new ArrayList<>();
        for (String project : plan.remove()) {
            Receipt receipt = uninstall(project);
            done.add("- " + project + ": " + receipt.message());
        }
        for (String project : plan.install()) {
            Receipt receipt = install(project);
            done.add("+ " + project + ": " + receipt.message());
        }
        if (done.isEmpty()) return new Receipt("Nothing to change — " + plan.reason(), false);
        return new Receipt(String.join(" | ", done), false);
    }

    private ModrinthModels.Version preferLoader(List<ModrinthModels.Version> versions) {
        for (String loader : LOADER_PREFERENCE) {
            Optional<ModrinthModels.Version> match = versions.stream()
                    .filter(version -> version.loaders().stream().anyMatch(l -> l.equalsIgnoreCase(loader))
                            && !version.files().isEmpty())
                    .findFirst();
            if (match.isPresent()) return match.get();
        }
        return versions.stream().filter(v -> !v.files().isEmpty())
                .findFirst().orElse(versions.get(0));
    }

    private static String guessLoader(ModrinthModels.Version version) {
        return version.loaders().stream().findFirst().orElse("unknown");
    }

    private void load() {
        if (!Files.exists(indexPath)) return;
        try {
            JsonObject root = gson.fromJson(Files.readString(indexPath), JsonObject.class);
            if (root == null || !root.has("mods") || !root.getAsJsonArray("mods").isJsonArray()) return;
            for (var element : root.getAsJsonArray("mods")) {
                if (!element.isJsonObject()) continue;
                JsonObject item = element.getAsJsonObject();
                String project = text(item, "projectId");
                if (project.isBlank()) continue;
                installed.put(project, new Installed(project, text(item, "moduleId"), text(item, "name"),
                        text(item, "versionId"), text(item, "versionName"), text(item, "fileName"),
                        text(item, "loader")));
            }
        } catch (Exception e) {
            // A corrupt index must never stop the game from booting.
        }
    }

    private void save() {
        try {
            JsonObject root = new JsonObject();
            JsonArray array = new JsonArray();
            for (Installed item : installed.values().stream()
                    .sorted(Comparator.comparing(Installed::projectId)).toList()) {
                JsonObject object = new JsonObject();
                object.addProperty("projectId", item.projectId());
                object.addProperty("moduleId", item.moduleId());
                object.addProperty("name", item.name());
                object.addProperty("versionId", item.versionId());
                object.addProperty("versionName", item.versionName());
                object.addProperty("fileName", item.fileName());
                object.addProperty("loader", item.loader());
                array.add(object);
            }
            root.add("mods", array);
            Files.createDirectories(modsDirectory);
            Files.writeString(indexPath, gson.toJson(root));
        } catch (IOException e) {
            // The in-memory state remains authoritative for this session.
        }
    }

    private static String text(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : "";
    }

    private static String root(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
