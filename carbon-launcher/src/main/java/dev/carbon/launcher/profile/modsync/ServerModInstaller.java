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
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Turns the channel namespaces learned from a server into an installed mod set.
 *
 * <p>The resolver deliberately prefers exact Modrinth matches and a curated
 * alias table over fuzzy search. Server channel names do not always equal the
 * Modrinth slug, and installing a similarly-named addon is worse than reporting
 * that a mod could not be resolved. Every downloaded jar is inspected, and its
 * provided mod ids (including nested jars) are used to update the coverage set
 * without launching the game.</p>
 */
public final class ServerModInstaller {
    public static final String MANIFEST_FILE = "server-mods.json";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_DEPENDENCY_DEPTH = 8;
    private static final int MAX_CANDIDATES = 5;

    /**
     * Confirmed channel namespace to Modrinth project mappings. Keep this list
     * small and verified: a wrong entry installs a wrong mod into every profile.
     */
    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("aeronautics", "create-aeronautics"),
            Map.entry("alexsmobs", "alexs-mobs-1.21.1"),
            Map.entry("atmosphere", "aeronautics-winds-and-weather"),
            Map.entry("bettercampfirepot", "cobblemon-better-campfire-pot"),
            Map.entry("carryon", "carry-on"),
            Map.entry("cbc_autotarget", "create-guardian-shooter"),
            Map.entry("chunkloaders", "chunk-loaders"),
            Map.entry("cinematic", "the_cinematic"),
            Map.entry("cobblemon_battle_tower", "cobblemon-battle-tower"),
            Map.entry("cobblemon_party_extras", "cobblemon-party-extras"),
            Map.entry("cobblemon_quick_battle", "cobblemon-quick-battle"),
            Map.entry("cobblemon_secret_base_trainer", "cobblemon-secret-base-trainer"),
            Map.entry("cobblemon_smartphone", "cobblemon-smartphone"),
            Map.entry("cobblemon_ultra_wormholes", "cobblemon-ultra-wormholes"),
            Map.entry("cobblemonintegrations", "cobblemon-integrations"),
            Map.entry("cobblenav", "cobblemon-pokenav"),
            Map.entry("companion_bonds", "perfectpartners"),
            Map.entry("cosmeticarmorreworked", "cosmetic-armor-reworked-forked"),
            Map.entry("crawlondemand", "crawl-on-demand"),
            Map.entry("create_bb", "blocks-bogies"),
            Map.entry("create_connected", "create-connected"),
            Map.entry("create_mobile_packages", "create-mobile-packages"),
            Map.entry("create_sa", "create-steam-n-rails-1.21.1"),
            Map.entry("createbigcannons", "create-big-cannons"),
            Map.entry("creeperoverhaul", "creeper-overhaul"),
            Map.entry("dummmmmmy", "mmmmmmmmmmmm"),
            Map.entry("easy_villagers", "easy-villagers"),
            Map.entry("effortlessbuilding", "effortless-building"),
            Map.entry("farmersdelight", "farmers-delight"),
            Map.entry("immersive_paintings", "immersive-paintings"),
            Map.entry("knightlib", "knight-lib"),
            Map.entry("legendarymonuments", "legendary-monuments"),
            Map.entry("linkedchests", "linked-chests"),
            Map.entry("mekanismgenerators", "mekanism-generators"),
            Map.entry("naturescompass", "natures-compass"),
            Map.entry("offroad", "create-aeronautics"),
            Map.entry("owo", "owo-lib"),
            Map.entry("ponder", "create"),
            Map.entry("refinedstorage", "refined-storage"),
            Map.entry("ritchiesprojectilelib", "rpl"),
            Map.entry("sereneseasons", "serene-seasons"),
            Map.entry("simulated", "create-aeronautics"),
            Map.entry("someassemblyrequired", "some-assembly-required"),
            Map.entry("sophisticatedbackpacks", "sophisticated-backpacks"),
            Map.entry("sophisticatedcore", "sophisticated-core"),
            Map.entry("sophisticatedstorage", "sophisticated-storage"),
            Map.entry("sophisticatedstoragecreateintegration", "sophisticated-storage-create-integration"),
            Map.entry("stockmarket", "kroia_stockmarket"),
            Map.entry("watut", "what-are-they-up-to"),
            Map.entry("weaponmaster_ydm", "weaponmaster"),
            Map.entry("wild_battle_api", "wild-battle-api")
    );

    /**
     * A few aliases intentionally point at a parent distribution whose jar
     * provides the channel namespace under a different mod id. These ids let a
     * later sync recognise that the namespace is already covered.
     */
    private static final Map<String, Set<String>> ALIAS_MOD_IDS = Map.of(
            "atmosphere", Set.of("aeronauticswinds"),
            "offroad", Set.of("aeronautics"),
            "simulated", Set.of("aeronautics"),
            "ponder", Set.of("ponder")
    );

    public record InstalledMod(String namespace, String projectId, String slug, String title,
                               String version, String fileName, String dependencyOf) {}

    public record Unresolved(String namespace, String reason) {}

    public record Result(int namespaceCount, List<InstalledMod> installed,
                         List<String> alreadyPresent, List<Unresolved> unresolved, Path manifest) {}

    private final ServerProfile profile;
    private final Path installRoot;
    private final Path modsDir;
    private final Path cacheDir;
    private final Path configDir;
    private final String gameVersion;
    private final String loader;
    private final ModrinthService modrinth;
    private final Consumer<String> status;

    private final Map<String, Path> providedFiles = new LinkedHashMap<>();
    private final Set<String> providedIds = new LinkedHashSet<>();
    private final Set<String> processedProjects = new HashSet<>();
    private final Map<String, String> previousCoverage = new LinkedHashMap<>();
    private final List<InstalledMod> installed = new ArrayList<>();
    private final List<String> alreadyPresent = new ArrayList<>();
    private final List<Unresolved> unresolved = new ArrayList<>();

    public ServerModInstaller(ServerProfile profile, Path installRoot, String gameVersion,
                              String loader, Consumer<String> status) {
        this(profile, installRoot, gameVersion, loader, new ModrinthService(), status);
    }

    public ServerModInstaller(ServerProfile profile, Path installRoot, String gameVersion,
                              String loader, ModrinthService modrinth, Consumer<String> status) {
        this.profile = profile;
        this.installRoot = installRoot.toAbsolutePath().normalize();
        this.modsDir = profile.modsDir(this.installRoot);
        this.cacheDir = profile.configDir(this.installRoot).resolve("mod-cache");
        this.configDir = profile.configDir(this.installRoot);
        this.gameVersion = gameVersion;
        this.loader = loader;
        this.modrinth = modrinth == null ? new ModrinthService() : modrinth;
        this.status = status == null ? message -> {} : status;
    }

    public Result install(ChannelCatalog catalog) throws IOException {
        Files.createDirectories(modsDir);
        Files.createDirectories(cacheDir);
        Files.createDirectories(configDir);
        readPreviousManifest();
        scanInstalledJars();

        Set<String> namespaces = catalog.namespaces();
        status.accept("Checking " + namespaces.size() + " mod channels…");

        for (String namespace : namespaces) {
            if (isSatisfied(namespace)) {
                alreadyPresent.add(namespace);
                continue;
            }
            try {
                resolveAndInstall(namespace);
            } catch (Exception error) {
                unresolved.add(new Unresolved(namespace, rootMessage(error)));
            }
            // Modrinth allows a steady request rate; a small pause keeps large
            // packs from tripping the rate limiter while still finishing fast.
            try {
                Thread.sleep(60L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        Path manifest = writeManifest(catalog);
        status.accept("Mod sync finished: " + installed.size() + " installed, "
                + alreadyPresent.size() + " already present, "
                + unresolved.size() + " unresolved.");
        return new Result(namespaces.size(), List.copyOf(installed),
                List.copyOf(alreadyPresent), List.copyOf(unresolved), manifest);
    }

    private void resolveAndInstall(String namespace) {
        List<Candidate> candidates = candidates(namespace);
        if (candidates.isEmpty()) {
            unresolved.add(new Unresolved(namespace,
                    "No compatible Modrinth project was found for this channel."));
            return;
        }
        List<String> attempts = new ArrayList<>();
        for (Candidate candidate : candidates) {
            try {
                String failure = tryInstall(candidate, namespace);
                if (failure == null) return;
                attempts.add(candidate.project().slug() + ": " + failure);
            } catch (Exception error) {
                attempts.add(candidate.project().slug() + ": " + rootMessage(error));
            }
        }
        unresolved.add(new Unresolved(namespace, String.join("; ", attempts)));
    }

    /**
     * Returns {@code null} on success, otherwise the reason this candidate was
     * rejected so the report can explain why a channel stayed uncovered.
     */
    private String tryInstall(Candidate candidate, String namespace)
            throws IOException, InterruptedException {
        ModrinthService.Project project = candidate.project();
        List<ModrinthService.Version> versions =
                modrinth.versions(project.id(), gameVersion, loader);
        if (versions.isEmpty()) return "No " + gameVersion + " " + loader + " version.";

        ModrinthService.Version version = pickVersion(versions);
        ModrinthService.FileInfo file = modrinth.primaryFile(version);
        if (file == null) return "The selected version has no jar file.";

        status.accept("Downloading " + project.title() + "…");
        Path cached = modrinth.download(file, cacheDir);
        ModJarInfo info = ModJarInfo.read(cached);
        boolean provides = providesNamespace(info, namespace)
                || (candidate.curated() && ALIAS_MOD_IDS.getOrDefault(namespace, Set.of())
                        .stream().anyMatch(id -> containsIgnoreCase(info.modIds(), id)));
        if (!provides && !candidate.curated()) {
            return "The downloaded jar provides " + info.modIds() + ", not " + namespace + ".";
        }
        if (info.topLevelIds().isEmpty() && !candidate.curated()) {
            return "The downloaded jar has no mod descriptor of its own.";
        }

        // Only the outer mod id can collide with an installed mod. A jar that
        // bundles a library which is already installed separately is normal
        // (NeoForge's JarJar resolves it), so nested ids must not block it.
        Set<String> duplicates = new LinkedHashSet<>(info.topLevelIds());
        duplicates.retainAll(providedIds);
        if (!duplicates.isEmpty()) {
            return "It would duplicate already installed mods " + duplicates + ".";
        }

        Path target = modsDir.resolve(cached.getFileName().toString());
        if (!Files.isRegularFile(target) || Files.mismatch(cached, target) != -1) {
            copy(cached, target);
        }
        info.modIds().forEach(id -> providedIds.add(id.toLowerCase(Locale.ROOT)));
        processedProjects.add(project.id());

        InstalledMod record = new InstalledMod(namespace, project.id(), project.slug(),
                project.title(), version.number(), target.getFileName().toString(), "");
        installed.add(record);
        status.accept("Installed " + project.title() + " " + version.number() + ".");

        installDependencies(version, project, namespace, 1);
        return null;
    }

    private void installDependencies(ModrinthService.Version parentVersion,
                                     ModrinthService.Project parentProject,
                                     String rootNamespace, int depth) {
        if (depth > MAX_DEPENDENCY_DEPTH) return;
        for (ModrinthService.Dependency dependency : parentVersion.dependencies()) {
            if (!"required".equalsIgnoreCase(dependency.type())) continue;
            String projectId = dependency.projectId();
            if (projectId == null || projectId.isBlank()) continue;
            if (!processedProjects.add(projectId)) continue;
            try {
                installDependency(dependency, parentProject, rootNamespace, depth);
            } catch (Exception error) {
                unresolved.add(new Unresolved("dependency:" + projectId,
                        "Required by " + parentProject.title() + ": " + rootMessage(error)));
            }
        }
    }

    private void installDependency(ModrinthService.Dependency dependency,
                                   ModrinthService.Project parentProject,
                                   String rootNamespace, int depth)
            throws IOException, InterruptedException {
        ModrinthService.Project project = modrinth.project(dependency.projectId()).orElse(null);
        if (project == null) {
            unresolved.add(new Unresolved("dependency:" + dependency.projectId(),
                    "Required by " + parentProject.title() + " but missing from Modrinth."));
            return;
        }

        ModrinthService.Version version = exactDependencyVersion(dependency.versionId());
        if (version == null) {
            List<ModrinthService.Version> versions =
                    modrinth.versions(project.id(), gameVersion, loader);
            if (versions.isEmpty()) {
                unresolved.add(new Unresolved("dependency:" + project.slug(),
                        "Required by " + parentProject.title() + " but has no "
                                + gameVersion + " " + loader + " version."));
                return;
            }
            version = pickVersion(versions);
        }

        ModrinthService.FileInfo file = modrinth.primaryFile(version);
        if (file == null) return;
        status.accept("Downloading dependency " + project.title() + "…");
        Path cached = modrinth.download(file, cacheDir);
        ModJarInfo info = ModJarInfo.read(cached);
        if (info.topLevelIds().isEmpty()) return;

        Set<String> duplicates = new LinkedHashSet<>(info.topLevelIds());
        duplicates.retainAll(providedIds);
        if (!duplicates.isEmpty()) {
            // A parent jar already provides this library. Installing a second
            // copy would make NeoForge reject the profile as a duplicate mod.
            return;
        }

        Path target = modsDir.resolve(cached.getFileName().toString());
        if (!Files.isRegularFile(target) || Files.mismatch(cached, target) != -1) {
            copy(cached, target);
        }
        info.modIds().forEach(id -> providedIds.add(id.toLowerCase(Locale.ROOT)));
        InstalledMod record = new InstalledMod(rootNamespace, project.id(), project.slug(),
                project.title(), version.number(), target.getFileName().toString(),
                parentProject.title());
        installed.add(record);
        status.accept("Installed dependency " + project.title() + ".");
        installDependencies(version, project, rootNamespace, depth + 1);
    }

    private ModrinthService.Version exactDependencyVersion(String versionId) {
        if (versionId == null || versionId.isBlank()) return null;
        Optional<ModrinthService.Version> exact = modrinth.version(versionId);
        if (exact.isEmpty()) return null;
        ModrinthService.Version version = exact.get();
        if (!version.gameVersions().contains(gameVersion)) return null;
        boolean loaderMatch = version.loaders().stream()
                .anyMatch(value -> value.equalsIgnoreCase(loader));
        return loaderMatch ? version : null;
    }

    private List<Candidate> candidates(String namespace) {
        Map<String, Candidate> ordered = new LinkedHashMap<>();

        String alias = ALIASES.get(namespace);
        if (alias != null) {
            modrinth.project(alias).ifPresent(project -> {
                if (hasCompatibleVersion(project)) {
                    ordered.putIfAbsent(project.id(), new Candidate(project, true));
                }
            });
        }

        for (String variant : slugVariants(namespace)) {
            modrinth.project(variant).ifPresent(project -> {
                if (hasCompatibleVersion(project)) {
                    ordered.putIfAbsent(project.id(), new Candidate(project, true));
                }
            });
        }

        // Exact name matching only. A fuzzy search here would happily install
        // "Backpacked: World of Color" for a server that actually needs the
        // CurseForge-only base mod, producing a very confusing broken client.
        if (ordered.size() < MAX_CANDIDATES) {
            List<ModrinthService.Project> hits = modrinth.search(
                    namespace.replace('_', ' ').replace('-', ' '), gameVersion, loader, 10);
            hits.stream()
                    .filter(project -> exactNameMatch(namespace, project))
                    .filter(this::hasCompatibleVersion)
                    .sorted(Comparator.comparingInt(ModrinthService.Project::downloads).reversed())
                    .forEach(project -> ordered.putIfAbsent(
                            project.id(), new Candidate(project, false)));
        }

        return new ArrayList<>(ordered.values()).subList(0, Math.min(ordered.size(), MAX_CANDIDATES));
    }

    private boolean hasCompatibleVersion(ModrinthService.Project project) {
        return !modrinth.versions(project.id(), gameVersion, loader).isEmpty();
    }

    private static List<String> slugVariants(String namespace) {
        String lower = namespace.toLowerCase(Locale.ROOT);
        LinkedHashSet<String> variants = new LinkedHashSet<>();
        variants.add(lower);
        variants.add(lower.replace('_', '-'));
        variants.add(lower.replace('-', '_'));
        variants.add(lower.replace("_", ""));
        variants.add(lower.replace("-", ""));
        return new ArrayList<>(variants);
    }

    private static boolean exactNameMatch(String namespace, ModrinthService.Project project) {
        String wanted = normalize(namespace);
        return wanted.equals(normalize(project.slug())) || wanted.equals(normalize(project.title()));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean providesNamespace(ModJarInfo info, String namespace) {
        if (containsIgnoreCase(info.modIds(), namespace)) return true;
        Set<String> aliasIds = ALIAS_MOD_IDS.get(namespace);
        return aliasIds != null && aliasIds.stream()
                .anyMatch(id -> containsIgnoreCase(info.modIds(), id));
    }

    private static boolean containsIgnoreCase(Set<String> values, String wanted) {
        for (String value : values) {
            if (value.equalsIgnoreCase(wanted)) return true;
        }
        return false;
    }

    private static ModrinthService.Version pickVersion(List<ModrinthService.Version> versions) {
        for (ModrinthService.Version version : versions) {
            if ("release".equalsIgnoreCase(version.type())) return version;
        }
        return versions.get(0);
    }

    private boolean isSatisfied(String namespace) {
        if (providedIds.contains(namespace)) return true;
        Set<String> aliasIds = ALIAS_MOD_IDS.get(namespace);
        if (aliasIds != null && aliasIds.stream().anyMatch(providedIds::contains)) return true;
        String previousFile = previousCoverage.get(namespace);
        return previousFile != null && Files.isRegularFile(modsDir.resolve(previousFile));
    }

    private void scanInstalledJars() {
        Map<String, Path> scanned = ModJarInfo.scanInstalled(modsDir);
        for (Map.Entry<String, Path> entry : scanned.entrySet()) {
            providedIds.add(entry.getKey().toLowerCase(Locale.ROOT));
            providedFiles.putIfAbsent(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
        }
    }

    private void readPreviousManifest() {
        Path manifest = configDir.resolve(MANIFEST_FILE);
        if (!Files.isRegularFile(manifest)) return;
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(manifest, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) return;
            JsonArray array = parsed.getAsJsonObject().has("installed")
                    ? parsed.getAsJsonObject().getAsJsonArray("installed") : null;
            if (array == null) return;
            for (JsonElement element : array) {
                if (!element.isJsonObject()) continue;
                JsonObject item = element.getAsJsonObject();
                String namespace = string(item, "namespace");
                String file = string(item, "file");
                String dependencyOf = string(item, "dependencyOf");
                if (namespace == null || namespace.isBlank() || file == null || file.isBlank()) continue;
                if (dependencyOf != null && !dependencyOf.isBlank()) continue;
                previousCoverage.put(namespace, file);
            }
        } catch (Exception ignored) {
            // A damaged report is not a reason to skip a sync.
        }
    }

    private Path writeManifest(ChannelCatalog catalog) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("savedAt", Instant.now().toString());
        root.addProperty("server", profile.address);
        root.addProperty("loader", profile.loader);
        root.addProperty("minecraftVersion", profile.minecraftVersion);
        root.addProperty("channelCount", catalog.channelCount());
        root.addProperty("namespaceCount", catalog.namespaceCount());

        JsonArray installedJson = new JsonArray();
        for (InstalledMod mod : installed) {
            JsonObject item = new JsonObject();
            item.addProperty("namespace", mod.namespace());
            item.addProperty("projectId", mod.projectId());
            item.addProperty("slug", mod.slug());
            item.addProperty("title", mod.title());
            item.addProperty("version", mod.version());
            item.addProperty("file", mod.fileName());
            item.addProperty("dependencyOf", mod.dependencyOf());
            installedJson.add(item);
        }
        root.add("installed", installedJson);

        JsonArray alreadyJson = new JsonArray();
        alreadyPresent.forEach(alreadyJson::add);
        root.add("alreadyPresent", alreadyJson);

        JsonArray unresolvedJson = new JsonArray();
        for (Unresolved item : unresolved) {
            JsonObject entry = new JsonObject();
            entry.addProperty("namespace", item.namespace());
            entry.addProperty("reason", item.reason());
            unresolvedJson.add(entry);
        }
        root.add("unresolved", unresolvedJson);

        Path file = configDir.resolve(MANIFEST_FILE);
        Files.writeString(file, GSON.toJson(root) + "\n", StandardCharsets.UTF_8);
        return file;
    }

    private static void copy(Path source, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.COPY_ATTRIBUTES);
        } catch (IOException attributesFailure) {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static String rootMessage(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null) root = root.getCause();
        String message = root.getMessage();
        return message == null || message.isBlank() ? root.getClass().getSimpleName() : message;
    }

    private record Candidate(ModrinthService.Project project, boolean curated) {}
}
