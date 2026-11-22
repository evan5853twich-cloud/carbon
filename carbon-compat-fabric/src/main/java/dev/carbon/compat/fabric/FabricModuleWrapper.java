package dev.carbon.compat.fabric;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.ModuleMetadata;

import java.lang.reflect.Method;

/**
 * Bridges a Fabric {@code ModInitializer} into Carbon's lifecycle.
 *
 * <p>Fabric API event registration is not yet emulated, so a Fabric mod that
 * only touches vanilla registries through Fabric API will report a clean
 * switch but will not receive those events until the API shim lands.
 */
public final class FabricModuleWrapper implements CarbonModule {
    private final ModuleMetadata metadata;
    private final ClassLoader loader;
    private Object initializer;

    public FabricModuleWrapper(ModuleMetadata metadata, ClassLoader loader) {
        this.metadata = metadata;
        this.loader = loader;
    }

    @Override
    public void onPreInit(ModuleContext context) {
        String className = metadata.entrypoint("main");
        if (className == null) return;
        try {
            Class<?> type = Class.forName(className, true, loader);
            initializer = type.getDeclaredConstructor().newInstance();
            invoke("onInitialize");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not initialize Fabric mod " + metadata.id(), e);
        } catch (LinkageError e) {
            throw new IllegalStateException("Cannot live-inject " + metadata.id()
                    + " because a Fabric API class is missing: " + e.getMessage(), e);
        }
    }

    @Override
    public void onClientInit(ModuleContext context) {
        invoke("onInitializeClient");
    }

    @Override
    public void onServerInit(ModuleContext context) {
        invoke("onInitializeServer");
    }

    @Override
    public void onShutdown(ModuleContext context) {
        invoke("onDisable");
        initializer = null;
    }

    /** Fabric has no universal disable contract; be conservative by default. */
    @Override
    public boolean canDisableLive() {
        return false;
    }

    private void invoke(String methodName) {
        if (initializer == null) return;
        try {
            Method method = initializer.getClass().getMethod(methodName);
            method.setAccessible(true);
            method.invoke(initializer);
        } catch (NoSuchMethodException ignored) {
            // Most Fabric mods only declare onInitialize.
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(methodName + " failed on " + metadata.id(), e);
        }
    }
}
