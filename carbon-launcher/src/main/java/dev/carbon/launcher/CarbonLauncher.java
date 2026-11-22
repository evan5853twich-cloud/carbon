package dev.carbon.launcher;

import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.CarbonLogger;
import dev.carbon.api.LifecyclePhase;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.compat.fabric.FabricModAdapter;
import dev.carbon.compat.neoforge.NeoForgeModAdapter;
import dev.carbon.core.CarbonException;
import dev.carbon.core.DirectoryApiProvider;
import dev.carbon.core.ModuleHandle;
import dev.carbon.core.ModuleManager;
import dev.carbon.core.transform.GameClassLoader;
import dev.carbon.core.transform.TransformerChain;
import dev.carbon.ingame.FiberHandshakeHook;
import dev.carbon.ingame.FiberKeyHook;
import dev.carbon.ingame.FiberScreenHook;
import dev.carbon.ingame.FiberService;
import dev.carbon.fiber.FiberApiSetup;
import dev.carbon.fiber.FiberEngine;
import dev.carbon.fiber.FiberModule;
import dev.carbon.version.VersionContribution;
import dev.carbon.version.VersionProfile;
import dev.carbon.version.VersionRegistry;
import dev.carbon.launcher.ui.LauncherApp;

import java.awt.GraphicsEnvironment;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Carbon's entry point. Boots the loader, modules and then the game. */
public final class CarbonLauncher {
    public static void main(String[] args) throws Exception {
        // No arguments means "open the desktop launcher". Every CLI/script entry
        // point passes explicit options and keeps the headless boot path.
        if (args.length == 0 && !GraphicsEnvironment.isHeadless()) {
            LauncherApp.main(args);
            return;
        }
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
            gameLoader = buildGameClassLoader(profile, options, logger, side);
            parent = gameLoader;
        }

        Path modsDir = options.modsDir;
        Files.createDirectories(modsDir);

        // Fabric and NeoForge mods compile against their loader APIs. Provision
        // those once into a private directory and expose them only to modules of
        // the matching loader, so both APIs can coexist in one live session.
        Path apiDir = options.apiDir != null ? options.apiDir : modsDir.resolveSibling("carbon-apis");
        FiberApiSetup.prepare(apiDir, profile.id(), logger);
        DirectoryApiProvider apiProvider = new DirectoryApiProvider(apiDir);

        ModuleManager manager = new ModuleManager(side, profile.id(), logger, parent, apiProvider);
        manager.registerAdapter(new FabricModAdapter());
        manager.registerAdapter(new NeoForgeModAdapter());

        FiberEngine fiber = new FiberEngine(manager, modsDir);
        manager.runtime().publish(FiberEngine.class, fiber);
        FiberService.set(fiber);
        manager.registerBuiltin(fiberMetadata(), new FiberModule());

        if (options.syncServer != null) {
            String[] target = ProtocolBridge.parseAddress(options.syncServer);
            int port = Integer.parseInt(target[1]);
            var info = fiber.probeServer(target[0], port);
            logger.info("Server probe: " + info.summary());
            var plan = fiber.reconcilePlan(info);
            logger.info("Mod sync: " + plan.reason() + " (add " + plan.install().size()
                    + ", remove " + plan.remove().size() + ")");
            logger.info(fiber.applyReconciliation(plan).message());
        }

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
        fiber.snapshot().forEach(row -> logger.info(String.format(
                "  %-24s %-10s %-10s %s",
                row.id(), row.loader(), row.state(), row.enabled() ? "ON" : "OFF")));

        if (gameLoader == null) {
            if (options.gameJar == null) logger.info("No --game-jar given; stopping after loader boot (dry run)");
            return;
        }
        String quickPlay = gameArgument(options.gameArgs, "--quickPlayMultiplayer");
        if (quickPlay != null) {
            System.setProperty("carbon.fiber.autoReconnect", "true");
            System.setProperty("carbon.fiber.quickPlayTarget", quickPlay);
        }
        MicrosoftAuth.Session session = applyAuthentication(options, logger);
        ProtocolBridge bridge = null;
        if (options.bridgeServer != null) {
            String[] target = ProtocolBridge.parseAddress(options.bridgeServer);
            int targetPort = Integer.parseInt(target[1]);
            bridge = new ProtocolBridge(logger, options.bridgeDir, target[0], targetPort,
                    options.bridgePort, ProtocolBridge.detectVersion(target[0], targetPort),
                    options.bridgeAccount || session != null, session);
            bridge.start();
            replaceGameArg(options.gameArgs, "--quickPlayMultiplayer", bridge.address());
            System.setProperty("carbon.fiber.quickPlayTarget", bridge.address());
        } else if (quickPlay != null && !isLocalTarget(ProtocolBridge.parseAddress(quickPlay)[0])) {
            String[] target = ProtocolBridge.parseAddress(quickPlay);
            int targetPort = Integer.parseInt(target[1]);
            var info = new dev.carbon.fiber.ServerModProbe().probe(target[0], targetPort);
            if (ProtocolBridge.needsTranslation(info, profile.id())) {
                logger.info("Cross-version target detected: " + info.summary() + "; routing through ViaProxy");
                bridge = new ProtocolBridge(logger, options.bridgeDir, target[0], targetPort,
                        options.bridgePort, ProtocolBridge.normalizeBackendVersion(info.version()),
                        session != null, session);
                bridge.start();
                replaceGameArg(options.gameArgs, "--quickPlayMultiplayer", bridge.address());
                System.setProperty("carbon.fiber.quickPlayTarget", bridge.address());
            } else {
                logger.info("Quick-play target matches " + profile.id() + "; joining directly");
            }
        }
        try {
            handoff(profile, side, gameLoader, options, logger);
        } finally {
            if (bridge != null) bridge.stop();
        }
    }

    private static ModuleMetadata fiberMetadata() {
        return ModuleMetadata.builder("carbon-fiber")
                .name("Fiber")
                .version("0.1.0")
                .description("Built-in live module manager")
                .environment(CarbonEnvironment.UNIVERSAL)
                .gameVersions("*")
                .main("dev.carbon.fiber.FiberModule")
                .hotSwappable(false)
                .build();
    }

    /** Returns the jar (or classes root) that contains a resource, without loading its classes. */
    private static URL codeSourceFromResource(String resource) throws Exception {
        URL url = CarbonLauncher.class.getClassLoader().getResource(resource);
        if (url == null) return null;
        if ("jar".equals(url.getProtocol())) {
            return ((java.net.JarURLConnection) url.openConnection()).getJarFileURL();
        }
        String external = url.toExternalForm();
        String suffix = "/" + resource;
        if (external.endsWith(suffix)) {
            return java.net.URI.create(external.substring(0, external.length() - suffix.length())).toURL();
        }
        return url;
    }

    private static GameClassLoader buildGameClassLoader(VersionProfile profile, Options options,
                                                        CarbonLogger logger, CarbonEnvironment side) throws Exception {
        List<URL> urls = new ArrayList<>();
        // Carbon classes that reference game types must be defined by the game loader.
        // Locate the ingame jar by resource URL — a .class literal would force the
        // parent loader to resolve Screen before the game jar is on any classpath.
        URL ingameLocation = codeSourceFromResource(
                "dev/carbon/ingame/FiberListScreen.class");
        if (ingameLocation != null) urls.add(ingameLocation);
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
        if (side == CarbonEnvironment.CLIENT) {
            chain.add(new FiberScreenHook(logger));
            chain.add(new FiberKeyHook(logger));
            chain.add(new FiberHandshakeHook(logger));
        }

        return new GameClassLoader(urls.toArray(URL[]::new),
                CarbonLauncher.class.getClassLoader(), chain, profile.id());
    }

    /**
     * Resolves a Microsoft account for real multiplayer. With no --login flag
     * the game keeps its existing game arguments (offline mode still works).
     */
    private static MicrosoftAuth.Session applyAuthentication(Options options, CarbonLogger logger) throws Exception {
        if (!options.login) return null;

        MicrosoftAuth auth = new MicrosoftAuth();
        Path sessionFile = options.sessionFile != null ? options.sessionFile
                : Path.of(System.getProperty("user.home"), ".carbon", "session.json");
        MicrosoftAuth.Session session = auth.load(sessionFile);

        if (session != null && auth.valid(session)) {
            logger.info("Using saved Microsoft account: " + session.username());
        } else {
            logger.info("Microsoft login required — device code flow starting");
            session = auth.login(message -> logger.info("  " + message));
            auth.save(session, sessionFile);
            logger.info("Logged in as " + session.username() + "; session cached to " + sessionFile);
        }

        replaceGameArg(options.gameArgs, "--username", session.username());
        replaceGameArg(options.gameArgs, "--uuid", session.dashedUuid());
        replaceGameArg(options.gameArgs, "--accessToken", session.accessToken());
        replaceGameArg(options.gameArgs, "--userType", "msa");
        logger.info("Multiplayer authentication enabled");
        return session;
    }

    private static boolean isLocalTarget(String host) {
        String value = host.trim().toLowerCase();
        return value.equals("127.0.0.1") || value.equals("localhost") || value.equals("0.0.0.0")
                || value.equals("::1");
    }

    private static String gameArgument(List<String> args, String key) {
        for (int i = 0; i < args.size(); i++) {
            if (args.get(i).equals(key) && i + 1 < args.size()) return args.get(i + 1);
        }
        return null;
    }

    private static void replaceGameArg(List<String> args, String key, String value) {
        for (int i = 0; i < args.size(); i++) {
            if (args.get(i).equals(key)) {
                if (i + 1 < args.size()) args.set(i + 1, value);
                else args.add(value);
                return;
            }
        }
        args.add(key);
        args.add(value);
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
        Path apiDir;
        boolean dryRun;
        boolean listVersions;
        boolean login;
        Path sessionFile;
        String bridgeServer;
        String syncServer;
        int bridgePort = 25568;
        boolean bridgeAccount;
        Path bridgeDir = Path.of("bridge");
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
                    case "--api-dir" -> options.apiDir = Path.of(next(args, ++i, arg));
                    case "--game-jar" -> options.gameJarArg = next(args, ++i, arg);
                    case "--library" -> options.libraries.add(Path.of(next(args, ++i, arg)));
                    case "--classpath-file" -> options.classpathFile = Path.of(next(args, ++i, arg));
                    case "--dry-run" -> options.dryRun = true;
                    case "--login" -> options.login = true;
                    case "--session-file" -> options.sessionFile = Path.of(next(args, ++i, arg));
                    case "--bridge-server" -> options.bridgeServer = next(args, ++i, arg);
                    case "--bridge-port" -> options.bridgePort = Integer.parseInt(next(args, ++i, arg));
                    case "--bridge-dir" -> options.bridgeDir = Path.of(next(args, ++i, arg));
                    case "--bridge-account" -> options.bridgeAccount = true;
                    case "--sync-server" -> options.syncServer = next(args, ++i, arg);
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
