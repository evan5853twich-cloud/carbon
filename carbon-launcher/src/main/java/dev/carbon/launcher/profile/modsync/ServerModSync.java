package dev.carbon.launcher.profile.modsync;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.installer.MinecraftInstaller;
import dev.carbon.launcher.profile.ServerProfile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Coordinates channel discovery and mod installation for one server profile.
 *
 * <p>The channel catalogue is cached per profile for a week. A normal Play
 * reuses it and only installs namespaces that are not covered yet. "Sync mods"
 * passes {@code forceDiscovery} so a changed server pack is picked up even
 * inside that window.</p>
 */
public final class ServerModSync {
    public static final String REPORT_FILE = "modsync.json";
    private static final Duration CACHE_AGE = Duration.ofDays(7);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record Options(boolean forceDiscovery, int memoryMb, int width, int height,
                          Path sessionFile) {}

    public record Result(ChannelCatalog catalog, ServerModInstaller.Result installer,
                         boolean discovered, Path report, List<String> warnings) {}

    private ServerModSync() {}

    public static Result sync(ServerProfile profile, Path installRoot, MinecraftInstaller.Result game,
                              MicrosoftAuth.Session session, Options options,
                              Consumer<String> status) throws Exception {
        Consumer<String> notify = status == null ? message -> {} : status;
        if (profile == null || !profile.isNeoForge()) {
            throw new IOException("Automatic mod sync is available for NeoForge server profiles.");
        }
        if (profile.address == null || profile.address.isBlank()) {
            throw new IOException("This profile has no server address.");
        }

        Path root = installRoot.toAbsolutePath().normalize();
        Path cacheFile = ChannelCatalog.cacheFile(profile, root);
        ChannelCatalog catalog = ChannelCatalog.load(cacheFile);
        List<String> warnings = new ArrayList<>();
        boolean discovered = false;

        boolean needsDiscovery = options.forceDiscovery()
                || catalog.isEmpty()
                || !ChannelCatalog.isFresh(cacheFile, CACHE_AGE);

        if (needsDiscovery) {
            try {
                catalog = ChannelDiscovery.discover(profile, root, game, session,
                        options.sessionFile(), options.memoryMb(), options.width(), options.height(),
                        notify);
                catalog.save(cacheFile);
                discovered = true;
            } catch (Exception error) {
                if (catalog.isEmpty()) throw error;
                String warning = "Channel discovery failed, so Carbon reused the saved list. "
                        + rootMessage(error);
                warnings.add(warning);
                notify.accept(warning);
            }
        } else {
            notify.accept("Using saved server channels (" + catalog.namespaceCount() + " mods).");
        }

        notify.accept("Installing missing server mods…");
        ServerModInstaller installer = new ServerModInstaller(
                profile, root, profile.minecraftVersion, "neoforge", notify);
        ServerModInstaller.Result install = installer.install(catalog);

        Path report = writeReport(profile, root, catalog, install, discovered, warnings);
        if (!install.unresolved().isEmpty()) {
            notify.accept(install.unresolved().size() + " channel(s) could not be installed automatically.");
        }
        return new Result(catalog, install, discovered, report, List.copyOf(warnings));
    }

    private static Path writeReport(ServerProfile profile, Path root, ChannelCatalog catalog,
                                    ServerModInstaller.Result result, boolean discovered,
                                    List<String> warnings) throws IOException {
        JsonObject report = new JsonObject();
        report.addProperty("savedAt", Instant.now().toString());
        report.addProperty("server", profile.address);
        report.addProperty("loader", profile.loader);
        report.addProperty("loaderVersion", profile.loaderVersion);
        report.addProperty("minecraftVersion", profile.minecraftVersion);
        report.addProperty("discovered", discovered);
        report.addProperty("channelCount", catalog.channelCount());
        report.addProperty("namespaceCount", catalog.namespaceCount());
        report.addProperty("installedCount", result.installed().size());
        report.addProperty("alreadyPresentCount", result.alreadyPresent().size());
        report.addProperty("unresolvedCount", result.unresolved().size());

        JsonArray installed = new JsonArray();
        for (ServerModInstaller.InstalledMod mod : result.installed()) {
            JsonObject item = new JsonObject();
            item.addProperty("namespace", mod.namespace());
            item.addProperty("slug", mod.slug());
            item.addProperty("title", mod.title());
            item.addProperty("version", mod.version());
            item.addProperty("file", mod.fileName());
            item.addProperty("dependencyOf", mod.dependencyOf());
            installed.add(item);
        }
        report.add("installed", installed);

        JsonArray unresolved = new JsonArray();
        for (ServerModInstaller.Unresolved item : result.unresolved()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("namespace", item.namespace());
            entry.addProperty("reason", item.reason());
            unresolved.add(entry);
        }
        report.add("unresolved", unresolved);

        JsonArray warningJson = new JsonArray();
        warnings.forEach(warningJson::add);
        report.add("warnings", warningJson);

        Path file = profile.configDir(root).resolve(REPORT_FILE);
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(report) + "\n", StandardCharsets.UTF_8);
        return file;
    }

    private static String rootMessage(Throwable throwable) {
        Throwable root = throwable;
        while (root.getCause() != null) root = root.getCause();
        String message = root.getMessage();
        return message == null || message.isBlank() ? root.getClass().getSimpleName() : message;
    }
}
