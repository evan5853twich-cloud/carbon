package dev.carbon.core;

import dev.carbon.api.CarbonEnvironment;
import dev.carbon.api.CarbonLogger;
import dev.carbon.api.CarbonRuntime;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.api.event.EventBus;

import java.nio.file.Path;
import java.util.Optional;

record ModuleContextImpl(
        ModuleMetadata metadata,
        CarbonRuntime runtime,
        ModuleClassLoader classLoader,
        Optional<Path> source
) implements ModuleContext {
    @Override
    public CarbonEnvironment environment() {
        return runtime.environment();
    }

    @Override
    public String gameVersion() {
        return runtime.gameVersion();
    }

    @Override
    public EventBus events() {
        return runtime.events();
    }

    @Override
    public CarbonLogger logger() {
        return runtime.logger().withPrefix(metadata.id());
    }
}
