package dev.carbon.compat.neoforge;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Locates the {@code @Mod("id")} class inside a NeoForge jar. */
public final class ModClassFinder {
    private static final String MOD_ANNOTATION = "Lnet/neoforged/fml/common/Mod;";
    private static final String LEGACY_ANNOTATION = "Lnet/minecraftforge/fml/common/Mod;";

    private ModClassFinder() {}

    public static Optional<String> find(Path jar, String modId) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            var entries = file.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;
                try (InputStream in = file.getInputStream(entry)) {
                    Optional<String> found = inspect(in.readAllBytes(), modId);
                    if (found.isPresent()) return found;
                } catch (RuntimeException ignored) {
                    // Not a readable class; keep scanning.
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<String> inspect(byte[] bytecode, String modId) {
        ClassReader reader = new ClassReader(bytecode);
        String[] owner = new String[1];
        ClassVisitor visitor = new ClassVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                if (!descriptor.equals(MOD_ANNOTATION) && !descriptor.equals(LEGACY_ANNOTATION)) {
                    return null;
                }
                return new AnnotationVisitor(Opcodes.ASM9) {
                    @Override
                    public void visit(String name, Object value) {
                        if ((name == null || name.equals("value")) && modId.equals(value)) {
                            owner[0] = reader.getClassName().replace('/', '.');
                        }
                    }
                };
            }
        };
        reader.accept(visitor, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return Optional.ofNullable(owner[0]);
    }
}
