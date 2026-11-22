package dev.carbon.core;

import java.net.URL;
import java.util.List;

/**
 * Supplies the loader API jars a module needs at runtime. Fabric mods need
 * Fabric API on their classloader; NeoForge mods need the FML/NeoForge jars.
 * Carbon keeps these out of the shared parent so each module gets only the
 * API for its own loader.
 */
public interface ApiJarProvider {
    /** Returns extra classpath entries for a module from {@code loaderId}. */
    List<URL> urlsFor(String loaderId);

    /** Provider used when no loader APIs are available. */
    static ApiJarProvider none() {
        return loaderId -> List.of();
    }
}
