package dev.carbon.compat.neoforge;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.ModuleMetadata;

/**
 * Instantiates the {@code @Mod} class and forwards the lifecycle methods that
 * have direct Carbon equivalents. Full FML event-bus emulation is a later
 * milestone; until then mods relying on it load but receive no events.
 */
public final class NeoForgeModuleWrapper implements CarbonModule {
    private final ModuleMetadata metadata;
    private final ClassLoader loader;
    private final String modClass;
    private Object instance;

    public NeoForgeModuleWrapper(ModuleMetadata metadata, ClassLoader loader, String modClass) {
        this.metadata = metadata;
        this.loader = loader;
        this.modClass = modClass;
    }

    @Override
    public void onPreInit(ModuleContext context) {
        if (modClass == null) return;
        try {
            Class<?> type = Class.forName(modClass, true, loader);
            instance = type.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not construct NeoForge mod " + metadata.id(), e);
        } catch (LinkageError e) {
            throw new IllegalStateException("Cannot live-inject " + metadata.id()
                    + " because a NeoForge/FML class is missing: " + e.getMessage(), e);
        }
        invoke("onPreInit");
    }

    @Override
    public void onInit(ModuleContext context) {
        invoke("onInit");
    }

    @Override
    public void onShutdown(ModuleContext context) {
        invoke("onShutdown");
        instance = null;
    }

    @Override
    public boolean canDisableLive() {
        return false;
    }

    public String modClass() {
        return modClass;
    }

    private void invoke(String method) {
        if (instance == null) return;
        try {
            var target = instance.getClass().getMethod(method);
            target.setAccessible(true);
            target.invoke(instance);
        } catch (NoSuchMethodException ignored) {
            // Optional NeoForge lifecycle hook.
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(method + " failed on " + metadata.id(), e);
        }
    }
}
