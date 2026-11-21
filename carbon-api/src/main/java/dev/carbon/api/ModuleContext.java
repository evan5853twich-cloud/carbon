package dev.carbon.api;

import dev.carbon.api.event.EventBus;

import java.nio.file.Path;
import java.util.Optional;

/** Everything a module is given at construction time. */
public interface ModuleContext {
    ModuleMetadata metadata();

    CarbonRuntime runtime();

    CarbonEnvironment environment();

    String gameVersion();

    EventBus events();

    CarbonLogger logger();

    ClassLoader classLoader();

    /** Jar the module was loaded from, if it came from disk. */
    Optional<Path> source();

    default <T> Optional<T> service(Class<T> type) {
        return runtime().service(type);
    }
}
