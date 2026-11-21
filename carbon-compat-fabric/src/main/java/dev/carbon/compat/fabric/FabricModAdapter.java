package dev.carbon.compat.fabric;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.api.spi.ModuleSourceAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** First-class Fabric source adapter. */
public final class FabricModAdapter implements ModuleSourceAdapter {
    public static final String DESCRIPTOR = "fabric.mod.json";

    @Override
    public String loaderId() {
        return "fabric";
    }

    @Override
    public boolean supports(Path jar) {
        try (JarFile file = new JarFile(jar.toFile())) {
            return file.getJarEntry(DESCRIPTOR) != null;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public Optional<ModuleMetadata> readMetadata(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            JarEntry entry = file.getJarEntry(DESCRIPTOR);
            if (entry == null) return Optional.empty();
            try (InputStream in = file.getInputStream(entry)) {
                return Optional.of(FabricModParser.parse(in));
            }
        }
    }

    @Override
    public CarbonModule createModule(ModuleMetadata metadata, ClassLoader loader) {
        return new FabricModuleWrapper(metadata, loader);
    }
}
