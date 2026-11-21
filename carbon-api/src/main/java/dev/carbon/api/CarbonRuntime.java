package dev.carbon.api;

import dev.carbon.api.event.EventBus;

/** The services a running Carbon loader exposes to modules. */
public interface CarbonRuntime {
    String gameVersion();

    CarbonEnvironment environment();

    EventBus events();

    CarbonLogger logger();

    /** Registry of shared services published by modules. */
    <T> void publish(Class<T> type, T instance);

    <T> java.util.Optional<T> service(Class<T> type);

    /** Posts a lifecycle phase to every enabled module. */
    void postLifecycle(LifecyclePhase phase);
}
