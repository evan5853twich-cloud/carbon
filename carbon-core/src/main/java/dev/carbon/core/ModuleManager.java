package dev.carbon.core;

import dev.carbon.api.CarbonApi;
import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.CarbonLogger;
import dev.carbon.api.CarbonModule;
import dev.carbon.api.LifecyclePhase;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.api.spi.ModuleSourceAdapter;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** Discovers, resolves, loads and hot-swaps modules. */
public final class ModuleManager {
    private static final List<LifecyclePhase> STARTUP_PHASES = List.of(
            LifecyclePhase.PRE_INIT,
            LifecyclePhase.INIT,
            LifecyclePhase.POST_INIT,
            LifecyclePhase.CLIENT_INIT,
            LifecyclePhase.SERVER_INIT,
            LifecyclePhase.READY
    );

    private final DefaultRuntime runtime;
    private final SimpleEventBus eventBus = new SimpleEventBus();
    private final CarbonLogger logger;
    private final Map<String, ModuleHandle> handles = new LinkedHashMap<>();
    private final List<ModuleSourceAdapter> adapters = new ArrayList<>();
    private final ClassLoader parentLoader;
    private final ApiJarProvider apiProvider;

    private LifecyclePhase currentPhase = LifecyclePhase.PRE_INIT;

    public ModuleManager(CarbonEnvironment environment, String gameVersion, CarbonLogger logger) {
        this(environment, gameVersion, logger, ModuleManager.class.getClassLoader());
    }

    public ModuleManager(CarbonEnvironment environment, String gameVersion, CarbonLogger logger,
                         ClassLoader parentLoader) {
        this(environment, gameVersion, logger, parentLoader, ApiJarProvider.none());
    }

    public ModuleManager(CarbonEnvironment environment, String gameVersion, CarbonLogger logger,
                         ClassLoader parentLoader, ApiJarProvider apiProvider) {
        this.logger = logger;
        this.parentLoader = parentLoader;
        this.apiProvider = apiProvider;
        this.runtime = new DefaultRuntime(gameVersion, environment, eventBus, logger);
        this.adapters.add(new CarbonModuleAdapter());
        CarbonApi.initialize(runtime);
    }

    public DefaultRuntime runtime() {
        return runtime;
    }

    public SimpleEventBus events() {
        return eventBus;
    }

    public CarbonLogger logger() {
        return logger;
    }

    public void registerAdapter(ModuleSourceAdapter adapter) {
        adapters.add(adapter);
    }

    public ModuleHandle registerBuiltin(ModuleMetadata metadata, CarbonModule instance) {
        if (handles.containsKey(metadata.id())) {
            throw new CarbonException("Module already registered: " + metadata.id());
        }
        ModuleClassLoader loader = new ModuleClassLoader(metadata.id(), new URL[0], parentLoader);
        ModuleHandle handle = new ModuleHandle(metadata, instance, loader, Optional.empty());
        handles.put(metadata.id(), handle);
        logger.info("Registered built-in module " + metadata);
        return handle;
    }

    public List<ModuleHandle> loadDirectory(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            logger.warn("Mods directory does not exist: " + directory);
            return List.of();
        }
        List<ModuleHandle> loaded = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path jar : files.filter(path -> path.toString().endsWith(".jar")).sorted().toList()) {
                try {
                    loaded.add(loadJar(jar));
                } catch (Exception e) {
                    logger.error("Could not load " + jar.getFileName(), e);
                }
            }
        }
        return loaded;
    }

    public ModuleHandle loadJar(Path jar) throws Exception {
        Optional<ResolvedSource> resolved = resolveSource(jar);
        if (resolved.isEmpty()) {
            throw new CarbonException("No module descriptor found in " + jar);
        }
        ResolvedSource source = resolved.get();
        if (handles.containsKey(source.metadata().id())) {
            throw new CarbonException("Duplicate module id: " + source.metadata().id());
        }

        ModuleClassLoader loader = new ModuleClassLoader(source.metadata().id(),
                classpathFor(jar, source.adapter()), parentLoader);
        CarbonModule instance = source.adapter().createModule(source.metadata(), loader);
        ModuleHandle handle = new ModuleHandle(source.metadata(), instance, loader, Optional.of(jar));
        handles.put(source.metadata().id(), handle);
        logger.info("Loaded " + source.metadata() + " via " + source.adapter().loaderId());
        return handle;
    }

    /**
     * Builds a module's private classpath: the module jar itself followed by the
     * API jars for its loader (Fabric API, NeoForge FML). Keeping these loader
     * APIs off the shared parent is what lets Fabric and NeoForge mods coexist
     * in one live session.
     */
    private URL[] classpathFor(Path jar, ModuleSourceAdapter adapter)
            throws java.net.MalformedURLException {
        List<URL> urls = new ArrayList<>();
        urls.add(jar.toUri().toURL());
        urls.addAll(apiProvider.urlsFor(adapter.loaderId()));
        return urls.toArray(URL[]::new);
    }

    /** Reads a jar through the registered adapters without loading or registering it. */
    public java.util.Optional<ModuleMetadata> describeJar(Path jar) throws IOException {
        return resolveSource(jar).map(ResolvedSource::metadata);
    }

    private Optional<ResolvedSource> resolveSource(Path jar) throws IOException {
        for (ModuleSourceAdapter adapter : adapters) {
            if (adapter.supports(jar)) {
                Optional<ModuleMetadata> metadata = adapter.readMetadata(jar);
                if (metadata.isPresent()) return Optional.of(new ResolvedSource(metadata.get(), adapter));
            }
        }
        return Optional.empty();
    }

    /** Validates the whole graph and returns modules in load order. */
    public List<ModuleHandle> resolveAll() {
        List<ModuleMetadata> ordered = DependencyResolver.resolve(allMetadata());
        List<ModuleHandle> result = new ArrayList<>();
        for (ModuleMetadata metadata : ordered) result.add(handles.get(metadata.id()));
        return result;
    }

    /** Enables a module and all of its dependencies, in dependency-first order. */
    public void enable(String id) {
        ModuleHandle handle = handles.get(id);
        if (handle == null) throw new CarbonException("Unknown module: " + id);
        if (handle.isEnabled()) return;
        if (!handle.metadata().environment().allows(runtime.environment())) {
            logger.info("Skipping " + id + " (environment " + handle.metadata().environment() + ")");
            return;
        }

        for (ModuleMetadata dependency : DependencyResolver.resolveSubset(allMetadata(), id)) {
            if (dependency.id().equals(id)) continue;
            enable(dependency.id());
        }

        ModuleHandle active;
        if (handle.state() == ModuleState.DISABLED || handle.state() == ModuleState.FAILED) {
            active = rebuild(handle);
        } else {
            active = handle;
        }

        try {
            ModuleContextImpl context = contextOf(active);
            for (LifecyclePhase phase : STARTUP_PHASES) {
                if (phase.ordinal() > currentPhase.ordinal()) break;
                if (phase == LifecyclePhase.CLIENT_INIT && runtime.environment() != CarbonEnvironment.CLIENT) continue;
                if (phase == LifecyclePhase.SERVER_INIT && runtime.environment() != CarbonEnvironment.SERVER) continue;
                active.instance().onLifecycle(phase, context);
            }
            active.setState(ModuleState.ENABLED);
            active.setFailure(null);
            logger.info("Enabled " + active.id());
        } catch (Throwable failure) {
            active.setState(ModuleState.FAILED);
            active.setFailure(failure);
            logger.error("Failed to enable " + active.id(), failure);
            throw new CarbonException("Failed to enable " + active.id(), failure);
        }
    }

    public void disable(String id) {
        ModuleHandle handle = handles.get(id);
        if (handle == null || !handle.isEnabled()) return;
        handle.setState(ModuleState.DISABLING);
        try {
            handle.instance().onLifecycle(LifecyclePhase.SHUTDOWN, contextOf(handle));
        } catch (Throwable failure) {
            logger.error("Module " + id + " threw during shutdown", failure);
        }
        eventBus.unregisterAll(handle.instance());
        if (handle.source().isPresent()) {
            try {
                handle.classLoader().close();
            } catch (IOException e) {
                logger.error("Could not close classloader for " + id, e);
            }
        }
        handles.remove(id);
        ModuleHandle disabled = new ModuleHandle(handle.metadata(), handle.instance(),
                handle.classLoader(), handle.source());
        disabled.setState(ModuleState.DISABLED);
        handles.put(id, disabled);
        logger.info("Disabled " + id);
    }

    /**
     * Fully removes a module from the registry, shutting it down and closing its
     * classloader first. Used by Fiber's store when uninstalling a jar at
     * runtime; unlike {@link #disable(String)} no disabled handle is retained.
     */
    public void remove(String id) {
        ModuleHandle handle = handles.get(id);
        if (handle == null) return;
        if (handle.isEnabled()) disable(id);
        handle = handles.get(id);
        if (handle == null) return;
        if (handle.source().isPresent()) {
            try {
                handle.classLoader().close();
            } catch (IOException e) {
                logger.error("Could not close classloader for " + id, e);
            }
        }
        handles.remove(id);
        eventBus.unregisterAll(handle.instance());
        logger.info("Removed " + id);
    }

    public void reload(String id) {
        disable(id);
        enable(id);
    }

    public void postLifecycle(LifecyclePhase phase) {
        currentPhase = phase;
        runtime.postLifecycle(phase);
        for (ModuleHandle handle : new ArrayList<>(handles.values())) {
            if (!handle.isEnabled()) continue;
            if (phase == LifecyclePhase.CLIENT_INIT && runtime.environment() != CarbonEnvironment.CLIENT) continue;
            if (phase == LifecyclePhase.SERVER_INIT && runtime.environment() != CarbonEnvironment.SERVER) continue;
            try {
                handle.instance().onLifecycle(phase, contextOf(handle));
            } catch (Throwable failure) {
                handle.setState(ModuleState.FAILED);
                handle.setFailure(failure);
                logger.error("Module " + handle.id() + " failed on " + phase, failure);
            }
        }
    }

    public LifecyclePhase currentPhase() {
        return currentPhase;
    }

    public Optional<ModuleHandle> get(String id) {
        return Optional.ofNullable(handles.get(id));
    }

    public boolean isEnabled(String id) {
        return handles.containsKey(id) && handles.get(id).isEnabled();
    }

    public Collection<ModuleHandle> handles() {
        return List.copyOf(handles.values());
    }

    public void shutdown() {
        for (String id : List.copyOf(handles.keySet())) {
            disable(id);
        }
        runtime.clearServices();
        CarbonApi.clear();
    }

    private ModuleHandle rebuild(ModuleHandle old) {
        handles.remove(old.id());
        if (old.source().isEmpty()) {
            ModuleHandle fresh = new ModuleHandle(old.metadata(), old.instance(),
                    old.classLoader(), Optional.empty());
            fresh.setState(ModuleState.LOADED);
            handles.put(old.id(), fresh);
            return fresh;
        }
        try {
            Optional<ResolvedSource> source = resolveSource(old.source().get());
            if (source.isEmpty()) throw new CarbonException("Source vanished: " + old.source().get());
            ModuleClassLoader loader = new ModuleClassLoader(old.id(),
                    classpathFor(old.source().get(), source.get().adapter()), parentLoader);
            CarbonModule instance = source.get().adapter().createModule(source.get().metadata(), loader);
            ModuleHandle fresh = new ModuleHandle(source.get().metadata(), instance, loader, old.source());
            handles.put(old.id(), fresh);
            return fresh;
        } catch (Exception e) {
            throw new CarbonException("Could not rebuild module " + old.id(), e);
        }
    }

    private ModuleContextImpl contextOf(ModuleHandle handle) {
        return new ModuleContextImpl(handle.metadata(), runtime, handle.classLoader(), handle.source());
    }

    private List<ModuleMetadata> allMetadata() {
        return handles.values().stream().map(ModuleHandle::metadata).toList();
    }

    private record ResolvedSource(ModuleMetadata metadata, ModuleSourceAdapter adapter) {}

    /** Default adapter for jars carrying Carbon's own descriptor. */
    private final class CarbonModuleAdapter implements ModuleSourceAdapter {
        @Override
        public String loaderId() {
            return "carbon";
        }

        @Override
        public boolean supports(Path jar) {
            try (java.util.jar.JarFile file = new java.util.jar.JarFile(jar.toFile())) {
                return file.getJarEntry(MetadataReader.DESCRIPTOR) != null;
            } catch (IOException e) {
                return false;
            }
        }

        @Override
        public Optional<ModuleMetadata> readMetadata(Path jar) throws IOException {
            return MetadataReader.findInJar(jar);
        }

        @Override
        public CarbonModule createModule(ModuleMetadata metadata, ClassLoader loader) throws Exception {
            String className = metadata.entrypoint("main");
            if (className == null) {
                throw new CarbonException("No entrypoint declared for " + metadata.id());
            }
            Class<?> type = Class.forName(className, true, loader);
            if (!CarbonModule.class.isAssignableFrom(type)) {
                throw new CarbonException(className + " does not implement CarbonModule");
            }
            return (CarbonModule) type.getDeclaredConstructor().newInstance();
        }
    }
}
