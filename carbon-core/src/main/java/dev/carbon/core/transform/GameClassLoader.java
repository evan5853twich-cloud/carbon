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

    /**
     * Carbon's screen class extends Minecraft's Screen, so it must be defined
     * by this loader (not the parent) to see mapped game types.
     */
    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (name.startsWith("dev.carbon.ingame.FiberListScreen")
                || name.startsWith("dev.carbon.ingame.FiberHandshakeBootstrap")) {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) loaded = findClass(name);
                if (resolve) resolveClass(loaded);
                return loaded;
            }
        }
        return super.loadClass(name, resolve);
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        String internal = name.replace('.', '/');
        String path = internal + ".class";
        if (!chain.watchedClasses().contains(internal)) {
            return super.findClass(name);
        }
        byte[] bytecode;
        try (var stream = getResourceAsStream(path)) {
            if (stream == null) throw new ClassNotFoundException(name);
            bytecode = stream.readAllBytes();
        } catch (java.io.IOException e) {
            throw new ClassNotFoundException(name, e);
        }

        byte[] transformed = chain.apply(internal, bytecode, new TransformContext(path, this, gameVersion));
        return defineClass(name, transformed, 0, transformed.length);
    }
}
