package dev.carbon.api;

import dev.carbon.api.event.EventBus;

/** Static entry point for modules that do not want context threaded through every call. */
public final class CarbonApi {
    private static volatile CarbonRuntime runtime;

    private CarbonApi() {}

    /** Installs (or replaces, e.g. on loader restart) the active runtime. */
    public static void initialize(CarbonRuntime newRuntime) {
        runtime = newRuntime;
    }

    /** Test hook. */
    public static void clear() {
        runtime = null;
    }

    public static CarbonRuntime runtime() {
        require();
        return runtime;
    }

    public static EventBus events() {
        return runtime().events();
    }

    public static String gameVersion() {
        return runtime().gameVersion();
    }

    public static CarbonLogger logger() {
        return runtime().logger();
    }

    private static void require() {
        if (runtime == null) throw new IllegalStateException("Carbon runtime is not initialized");
    }
}
