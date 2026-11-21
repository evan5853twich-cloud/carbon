package dev.carbon.core;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;

/**
 * One classloader per module. This is what makes Hotwire possible: closing the
 * loader drops the jar handles, and dropping all references lets the JVM unload
 * the module's classes.
 */
public final class ModuleClassLoader extends URLClassLoader {
    private static final List<String> PARENT_ONLY = List.of(
            "java.", "javax.", "jdk.", "sun.",
            "dev.carbon.api.", "dev.carbon.core.",
            "net.minecraft.", "org.slf4j.", "org.apache.logging.log4j."
    );

    private final String moduleId;

    public ModuleClassLoader(String moduleId, URL[] urls, ClassLoader parent) {
        super("carbon-module-" + moduleId, urls, parent);
        this.moduleId = moduleId;
    }

    public String moduleId() {
        return moduleId;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> result = findLoadedClass(name);
            if (result == null) {
                if (isParentOnly(name)) {
                    result = getParent().loadClass(name);
                } else {
                    try {
                        result = findClass(name);
                    } catch (ClassNotFoundException missing) {
                        result = getParent().loadClass(name);
                    }
                }
            }
            if (resolve) resolveClass(result);
            return result;
        }
    }

    private static boolean isParentOnly(String name) {
        for (String prefix : PARENT_ONLY) {
            if (name.startsWith(prefix)) return true;
        }
        return false;
    }

    public int loadedClassCount() {
        try {
            Class<?> clazz = Class.forName("java.lang.ClassLoader");
            var field = clazz.getDeclaredField("classes");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            var classes = (java.util.Vector<Class<?>>) field.get(this);
            return classes.size();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return -1;
        }
    }

    @Override
    public void close() throws IOException {
        super.close();
    }
}
