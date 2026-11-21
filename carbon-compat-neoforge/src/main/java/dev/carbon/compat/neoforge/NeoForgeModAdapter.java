package dev.carbon.compat.neoforge;

import dev.carbon.api.CarbonModule;
import dev.carbon.api.ModuleMetadata;
import dev.carbon.api.spi.ModuleSourceAdapter;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** First-class NeoForge source adapter. */
public final class NeoForgeModAdapter implements ModuleSourceAdapter {
    public static final String MODS_TOML = "META-INF/neoforge.mods.toml";
    public static final String LEGACY_MODS_TOML = "META-INF/mods.toml";

    @Override
    public String loaderId() {
        return "neoforge";
    }

    @Override
    public boolean supports(Path jar) {
        try (JarFile file = new JarFile(jar.toFile())) {
            return file.getJarEntry(MODS_TOML) != null || file.getJarEntry(LEGACY_MODS_TOML) != null;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public Optional<ModuleMetadata> readMetadata(Path jar) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            JarEntry entry = file.getJarEntry(MODS_TOML);
            if (entry == null) entry = file.getJarEntry(LEGACY_MODS_TOML);
            if (entry == null) return Optional.empty();
            try (InputStream in = file.getInputStream(entry)) {
                return Optional.of(NeoForgeModParser.parse(in));
            }
        }
    }

    @Override
    public CarbonModule createModule(ModuleMetadata metadata, ClassLoader loader) throws Exception {
        Optional<String> modClass = ModClassFinder.find(sourceOf(loader), metadata.id());
        return new NeoForgeModuleWrapper(metadata, loader, modClass.orElse(null));
    }

    /**
     * The loader only hands us a ClassLoader here; recover the jar path from
     * its URLs when possible so the {@code @Mod} scan can run.
     */
    private Path sourceOf(ClassLoader loader) throws IOException {
        if (loader instanceof java.net.URLClassLoader urls) {
            for (var url : urls.getURLs()) {
                if ("file".equals(url.getProtocol())) {
                    try {
                        return java.nio.file.Path.of(url.toURI());
                    } catch (java.net.URISyntaxException e) {
                        throw new IOException("Invalid module jar URL: " + url, e);
                    }
                }
            }
        }
        throw new IOException("Cannot determine jar path for NeoForge entrypoint scan");
    }
}
