package dev.carbon.core;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleMetadata;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.Optional;

/** Runtime state for a single loaded module. */
public final class ModuleHandle {
    private final ModuleMetadata metadata;
    private final CarbonModule instance;
    private final ModuleClassLoader classLoader;
    private final Optional<Path> source;
    private final WeakReference<ClassLoader> weakLoader;
    private volatile ModuleState state = ModuleState.LOADED;
    private volatile Throwable lastFailure;

    public ModuleHandle(ModuleMetadata metadata, CarbonModule instance,
                        ModuleClassLoader classLoader, Optional<Path> source) {
        this.metadata = metadata;
        this.instance = instance;
        this.classLoader = classLoader;
        this.source = source;
        this.weakLoader = new WeakReference<>(classLoader);
    }

    public ModuleMetadata metadata() { return metadata; }
    public String id() { return metadata.id(); }
    public CarbonModule instance() { return instance; }
    public ModuleClassLoader classLoader() { return classLoader; }
    public Optional<Path> source() { return source; }
    public ModuleState state() { return state; }
    public Optional<Throwable> lastFailure() { return Optional.ofNullable(lastFailure); }

    public boolean isEnabled() {
        return state == ModuleState.ENABLED;
    }

    public WeakReference<ClassLoader> weakLoader() {
        return weakLoader;
    }

    void setState(ModuleState state) {
        this.state = state;
    }

    void setFailure(Throwable failure) {
        this.lastFailure = failure;
    }

    @Override
    public String toString() {
        return metadata + " {" + state + "}";
    }
}
