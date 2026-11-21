package dev.carbon.launcher;

import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.CarbonLogger;
import dev.carbon.api.LifecyclePhase;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.compat.fabric.FabricModAdapter;
import dev.carbon.compat.neoforge.NeoForgeModAdapter;
import dev.carbon.core.CarbonException;
import dev.carbon.core.ModuleHandle;
import dev.carbon.core.ModuleManager;
import dev.carbon.core.transform.GameClassLoader;
import dev.carbon.core.transform.TransformerChain;
import dev.carbon.hotwire.HotwireEngine;
import dev.carbon.hotwire.HotwireModule;
import dev.carbon.version.VersionContribution;
import dev.carbon.version.VersionProfile;
import dev.carbon.version.VersionRegistry;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Carbon's entry point. Boots the loader, modules and then the game. */
public final class CarbonLauncher {
    public static void main(String[] args) throws Exception {
        Options options = Options.parse(args);
        CarbonLogger logger = CarbonLogger.of("Launcher");

        if (options.listVersions) {
            VersionRegistry.all().values().forEach(profile ->
                    logger.info("Available: " + profile + (profile.id().equals("1.21.1") ? " [default]" : "")));
            return;
        }

        String versionId = options.version == null ? VersionRegistry.defaultVersion() : options.version;
        VersionProfile profile = VersionRegistry.get(versionId).orElseThrow(() ->
                new CarbonException("Unsupported Minecraft version '" + versionId
                        + "'. Available: " + VersionRegistry.all().keySet()));
        logger.info("Booting Carbon for " + profile);

        CarbonEnvironment side = options.side;

        GameClassLoader gameLoader = null;
        ClassLoader parent = CarbonLauncher.class.getClassLoader();
        if (!options.dryRun && options.gameJar != null) {
            gameLoader = buildGameClassLoader(profile, options, logger);
            parent = gameLoader;
        }

        ModuleManager manager = new ModuleManager(side, profile.id(), logger, parent);
        manager.registerAdapter(new FabricModAdapter());
        manager.registerAdapter(new NeoForgeModAdapter());

        Path modsDir = options.modsDir;
        Files.createDirectories(modsDir);

        HotwireEngine hotwire = new HotwireEngine(manager, modsDir);
        manager.runtime().publish(HotwireEngine.class, hotwire);
        manager.registerBuiltin(hotwireMetadata(), new HotwireModule());

        manager.loadDirectory(modsDir);
        for (ModuleHandle handle : manager.resolveAll()) {
            manager.enable(handle.id());
        }

        manager.postLifecycle(LifecyclePhase.INIT);
        manager.postLifecycle(LifecyclePhase.POST_INIT);
        manager.postLifecycle(side == CarbonEnvironment.CLIENT
                ? LifecyclePhase.CLIENT_INIT : LifecyclePhase.SERVER_INIT);
        manager.postLifecycle(LifecyclePhase.READY);

        logger.info("Loaded modules: " + manager.handles().size());
        hotwire.snapshot().forEach(row -> logger.info(String.format(
                "  %-24s %-10s %-10s %s",
                row.id(), row.loader(), row.state(), row.enabled() ? "ON" : "OFF")));

        if (gameLoader == null) {
            if (options.gameJar == null) logger.info("No --game-jar given; stopping after loader boot (dry run)");
            return;
        }
        handoff(profile, side, gameLoader, options, logger);
    }

    private static ModuleMetadata hotwireMetadata() {
        return ModuleMetadata.builder("carbon-hotwire")
                .name("Hotwire")
                .version("0.1.0")
                .description("Built-in live module manager")
                .environment(CarbonEnvironment.UNIVERSAL)
                .gameVersions("*")
                .main("dev.carbon.hotwire.HotwireModule")
                .hotSwappable(false)
                .build();
    }

    private static GameClassLoader buildGameClassLoader(VersionProfile profile, Options options,
                                                        CarbonLogger logger) throws Exception {
        List<URL> urls = new ArrayList<>();
        urls.add(options.gameJar.toUri().toURL());
        for (Path library : options.libraries) urls.add(library.toUri().toURL());
        if (options.classpathFile != null) {
            for (String line : Files.readAllLines(options.classpathFile)) {
                if (!line.isBlank()) urls.add(Path.of(line.trim()).toUri().toURL());
            }
        }

        VersionContribution contribution = VersionRegistry.contribution(profile.id()).orElseThrow();
        TransformerChain chain = new TransformerChain(logger);
        chain.addAll(contribution.transformers());

        return new GameClassLoader(urls.toArray(URL[]::new),
                CarbonLauncher.class.getClassLoader(), chain, profile.id());
    }

    private static void handoff(VersionProfile profile, CarbonEnvironment side,
                                GameClassLoader gameLoader, Options options, CarbonLogger logger)
            throws Exception {
        String mainClass = side == CarbonEnvironment.CLIENT ? profile.clientMain() : profile.serverMain();
        logger.info("Handing off to " + mainClass);
        Thread.currentThread().setContextClassLoader(gameLoader);
        Class<?> main = Class.forName(mainClass, true, gameLoader);
        main.getMethod("main", String[].class).invoke(null, (Object) options.gameArgs.toArray(String[]::new));
    }

    /** Parsed command line. */
    static final class Options {
        String version;
        String gameJarArg;
        Path gameJar;
        Path classpathFile;
        CarbonEnvironment side = CarbonEnvironment.CLIENT;
        Path modsDir = Path.of("mods");
        boolean dryRun;
        boolean listVersions;
        final List<Path> libraries = new ArrayList<>();
        final List<String> gameArgs = new ArrayList<>();

        static Options parse(String[] args) {
            Options options = new Options();
            boolean gameArgsStarted = false;
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if (gameArgsStarted) {
                    options.gameArgs.add(arg);
                    continue;
                }
                switch (arg) {
                    case "--version" -> options.version = next(args, ++i, arg);
                    case "--side" -> options.side = switch (next(args, ++i, arg)) {
                        case "server" -> CarbonEnvironment.SERVER;
                        default -> CarbonEnvironment.CLIENT;
                    };
                    case "--mods" -> options.modsDir = Path.of(next(args, ++i, arg));
                    case "--game-jar" -> options.gameJarArg = next(args, ++i, arg);
                    case "--library" -> options.libraries.add(Path.of(next(args, ++i, arg)));
                    case "--classpath-file" -> options.classpathFile = Path.of(next(args, ++i, arg));
                    case "--dry-run" -> options.dryRun = true;
                    case "--list-versions" -> options.listVersions = true;
                    case "--" -> gameArgsStarted = true;
                    default -> throw new CarbonException("Unknown option: " + arg);
                }
            }
            if (options.gameJarArg != null) options.gameJar = Path.of(options.gameJarArg);
            return options;
        }

        private static String next(String[] args, int index, String option) {
            if (index >= args.length) throw new CarbonException("Missing value for " + option);
            return args[index];
        }
    }
}
