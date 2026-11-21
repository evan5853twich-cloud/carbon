package dev.carbon.core.transform;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * Loads the mapped Minecraft jar and applies Carbon transformers before class
 * definition. This is the injection point that replaces a Forge/Fabric patcher.
 */
public final class GameClassLoader extends URLClassLoader {
    private final TransformerChain chain;
    private final String gameVersion;

    public GameClassLoader(URL[] gameJars, ClassLoader parent, TransformerChain chain, String gameVersion) {
        super("carbon-game", gameJars, parent);
        this.chain = chain;
        this.gameVersion = gameVersion;
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        String path = name.replace('.', '/') + ".class";
        if (!chain.watchedClasses().contains(path)) {
            return super.findClass(name);
        }
        byte[] bytecode;
        try (var stream = getResourceAsStream(path)) {
            if (stream == null) throw new ClassNotFoundException(name);
            bytecode = stream.readAllBytes();
        } catch (java.io.IOException e) {
            throw new ClassNotFoundException(name, e);
        }

        byte[] transformed = chain.apply(path, bytecode, new TransformContext(path, this, gameVersion));
        return defineClass(name, transformed, 0, transformed.length);
    }
}
