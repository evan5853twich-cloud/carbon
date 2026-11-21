package dev.carbon.core;

import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.CarbonLogger;
import dev.carbon.api.CarbonRuntime;
import dev.carbon.api.LifecyclePhase;
import dev.carbon.api.event.EventBus;
import dev.carbon.api.event.LifecycleEvent;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Concrete runtime shared by all modules in one loader instance. */
public final class DefaultRuntime implements CarbonRuntime {
    private final String gameVersion;
    private final CarbonEnvironment environment;
    private final EventBus events;
    private final CarbonLogger logger;
    private final Map<Class<?>, Object> services = new ConcurrentHashMap<>();

    public DefaultRuntime(String gameVersion, CarbonEnvironment environment,
                          EventBus events, CarbonLogger logger) {
        this.gameVersion = gameVersion;
        this.environment = environment;
        this.events = events;
        this.logger = logger;
    }

    @Override
    public String gameVersion() { return gameVersion; }

    @Override
    public CarbonEnvironment environment() { return environment; }

    @Override
    public EventBus events() { return events; }

    @Override
    public CarbonLogger logger() { return logger; }

    @Override
    public <T> void publish(Class<T> type, T instance) {
        services.put(type, instance);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<T> service(Class<T> type) {
        return Optional.ofNullable((T) services.get(type));
    }

    @Override
    public void postLifecycle(LifecyclePhase phase) {
        events.post(new LifecycleEvent(phase, "*"));
    }

    public void clearServices() {
        services.clear();
    }
}
