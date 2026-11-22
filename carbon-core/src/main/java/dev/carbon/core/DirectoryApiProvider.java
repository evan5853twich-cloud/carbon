package dev.carbon.core;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Serves loader API jars from {@code <root>/<loaderId>/*.jar}, for example
 * {@code carbon-apis/fabric/fabric-api.jar} and {@code carbon-apis/neoforge/*.jar}.
 * The directory is populated once by {@code FiberApiSetup}; after that it is
 * just a local classpath lookup, so enabling a module never waits on network.
 */
public final class DirectoryApiProvider implements ApiJarProvider {
    private final Path root;

    public DirectoryApiProvider(Path root) {
        this.root = root;
    }

    public Path root() {
        return root;
    }

    @Override
    public List<URL> urlsFor(String loaderId) {
        if (loaderId == null || loaderId.isBlank() || "carbon".equalsIgnoreCase(loaderId)) {
            return List.of();
        }
        Path directory = root.resolve(loaderId);
        if (!Files.isDirectory(directory)) return List.of();
        List<URL> urls = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path jar : files.filter(path -> path.toString().endsWith(".jar")).sorted().toList()) {
                urls.add(jar.toUri().toURL());
            }
        } catch (IOException e) {
            // A missing/unreadable API directory just means this loader gets no
            // extra classes; the module wrapper will report the missing class.
        }
        return urls;
    }
}
