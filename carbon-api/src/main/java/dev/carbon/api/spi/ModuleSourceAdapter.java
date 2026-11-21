package dev.carbon.api.spi;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleMetadata;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Implemented by loader compatibility layers (Fabric, NeoForge, ...).
 * An adapter turns a foreign jar into Carbon's unified descriptor and wraps
 * its entrypoints in a {@link CarbonModule} so the rest of the loader never
 * needs to know which ecosystem the jar came from.
 */
public interface ModuleSourceAdapter {
    String loaderId();

    boolean supports(Path jar);

    Optional<ModuleMetadata> readMetadata(Path jar) throws IOException;

    CarbonModule createModule(ModuleMetadata metadata, ClassLoader loader) throws Exception;
}
