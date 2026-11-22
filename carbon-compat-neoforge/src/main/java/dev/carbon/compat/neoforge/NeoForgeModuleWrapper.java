package dev.carbon.compat.neoforge;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleContext;
import dev.carbon.api.ModuleMetadata;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
        bootstrapEnvironment();
        try {
            Class<?> type = Class.forName(modClass, true, loader);
            instance = construct(type);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Could not construct NeoForge mod " + metadata.id(), e);
        } catch (LinkageError e) {
            throw new IllegalStateException("Cannot live-inject " + metadata.id()
                    + " because a NeoForge/FML class is missing: " + e.getMessage(), e);
        }
        invoke("onPreInit");
    }

    /**
     * Real {@code @Mod} classes rarely have a no-arg constructor: FML normally
     * injects an {@code IEventBus} and/or {@code ModContainer}. Provide those
     * from the API jars so ordinary NeoForge mods can be instantiated live.
     */
    private Object construct(Class<?> type) throws ReflectiveOperationException {
        try {
            Constructor<?> empty = type.getDeclaredConstructor();
            empty.setAccessible(true);
            return empty.newInstance();
        } catch (NoSuchMethodException ignored) {
            // Fall through to constructor injection.
        }

        Object eventBus = null;
        Object modContainer = null;
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            Object[] arguments = new Object[parameters.length];
            boolean supported = true;
            for (int i = 0; i < parameters.length; i++) {
                String name = parameters[i].getName();
                if (name.equals("net.neoforged.bus.api.IEventBus")) {
                    if (eventBus == null) eventBus = buildEventBus();
                    arguments[i] = eventBus;
                } else if (name.equals("net.neoforged.fml.ModContainer")) {
                    if (modContainer == null) modContainer = buildModContainer();
                    arguments[i] = modContainer;
                } else {
                    supported = false;
                    break;
                }
            }
            if (supported) {
                constructor.setAccessible(true);
                return constructor.newInstance(arguments);
            }
        }

        // Last resort: bypass the constructor entirely. Static initialization
        // has already run, so the class is linked; a mod that needs more than
        // FML's standard injections cannot be fully initialized here anyway.
        return allocate(type);
    }

    private Object buildEventBus() throws ReflectiveOperationException {
        Class<?> builderType = Class.forName("net.neoforged.bus.api.BusBuilder", false, loader);
        Object builder = builderType.getMethod("builder").invoke(null);
        return builderType.getMethod("build").invoke(builder);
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

    /**
     * FML normally fills these static fields during its boot. Mod constructors
     * read them immediately (for example to pick a client-only listener), so
     * set them on this module's own copy of the FML classes before loading it.
     */
    private void bootstrapEnvironment() {
        try {
            // Initialize first: the static initializer would otherwise overwrite
            // the value we write below when the mod class first touches it.
            Class<?> environment = Class.forName("net.neoforged.fml.loading.FMLEnvironment", true, loader);
            Class<?> distType = Class.forName("net.neoforged.api.distmarker.Dist", true, loader);
            Object client = Enum.valueOf(distType.asSubclass(Enum.class), "CLIENT");
            setStaticFinal(environment.getDeclaredField("dist"), client);

            Class<?> paths = Class.forName("net.neoforged.fml.loading.FMLPaths", true, loader);
            paths.getMethod("loadAbsolutePaths", Path.class)
                    .invoke(null, Path.of(System.getProperty("user.dir", ".")).toAbsolutePath());
        } catch (Throwable ignored) {
            // A mod that does not read FMLEnvironment works without this too.
        }
    }

    /**
     * Builds a real FMLModContainer with a minimal IModInfo proxy. Mods use the
     * container's mod id as a key when registering config specs, so an
     * Unsafe-allocated blank container is not enough.
     */
    private Object buildModContainer() throws ReflectiveOperationException {
        Class<?> infoType = Class.forName("net.neoforged.neoforgespi.language.IModInfo", false, loader);
        Object info = Proxy.newProxyInstance(loader, new Class<?>[]{infoType}, (proxy, method, args) ->
                switch (method.getName()) {
                    case "getModId", "getDisplayName", "getNamespace" -> metadata.id();
                    case "getDescription" -> "";
                    case "getModProperties" -> Map.of();
                    case "getUpdateURL", "getModURL", "getLogoFile" -> Optional.empty();
                    case "getLogoBlur" -> false;
                    case "getDependencies", "getForgeFeatures" -> List.of();
                    case "getOwningFile" -> buildModFileInfo();
                    default -> null;
                });
        Class<?> containerType = Class.forName(
                "net.neoforged.fml.javafmlmod.FMLModContainer", false, loader);
        Class<?> scanType = Class.forName(
                "net.neoforged.neoforgespi.language.ModFileScanData", false, loader);
        var constructor = containerType.getConstructor(
                infoType, List.class, scanType, ModuleLayer.class);
        return constructor.newInstance(info, List.of(), scanType.getConstructor().newInstance(),
                ModuleLayer.boot());
    }

    private Object buildModFileInfo() throws ReflectiveOperationException {
        Class<?> type = Class.forName("net.neoforged.neoforgespi.language.IModFileInfo", false, loader);
        return Proxy.newProxyInstance(loader, new Class<?>[]{type}, (proxy, method, args) ->
                switch (method.getName()) {
                    // FMLModContainer resolves this against the supplied
                    // ModuleLayer; java.base always exists there.
                    case "moduleName" -> "java.base";
                    case "versionString", "getLicense" -> "";
                    case "getMods", "requiredLanguageLoaders", "usesServices" -> List.of();
                    case "getFileProperties" -> Map.of();
                    case "showAsResourcePack", "showAsDataPack" -> false;
                    default -> null;
                });
    }

    /** Writes a {@code static final} field through Unsafe (reflection alone refuses). */
    private void setStaticFinal(Field field, Object value) throws ReflectiveOperationException {
        field.setAccessible(true);
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeType.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);
        long offset = (Long) unsafeType.getMethod("staticFieldOffset", Field.class)
                .invoke(unsafe, field);
        Object base = unsafeType.getMethod("staticFieldBase", Field.class).invoke(unsafe, field);
        unsafeType.getMethod("putObject", Object.class, long.class, Object.class)
                .invoke(unsafe, base, offset, value);
    }

    /** Allocates an instance without calling a constructor (for abstract FML types). */
    private Object allocate(Class<?> type) throws ReflectiveOperationException {
        Class<?> unsafeType = Class.forName("sun.misc.Unsafe");
        var field = unsafeType.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Object unsafe = field.get(null);
        Method allocateInstance = unsafeType.getMethod("allocateInstance", Class.class);
        return allocateInstance.invoke(unsafe, type);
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
