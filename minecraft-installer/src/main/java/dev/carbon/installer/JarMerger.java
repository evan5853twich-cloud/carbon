package dev.carbon.installer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Merges the official client and server jars so both sides are remappable. */
final class JarMerger {
    private JarMerger() {}

    static void merge(Path client, Path server, Path output) throws IOException {
        Files.createDirectories(output.getParent());
        Set<String> written = new HashSet<>();
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(output))) {
            for (Path source : new Path[]{client, server}) {
                try (ZipFile zip = new ZipFile(source.toFile())) {
                    var entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        ZipEntry entry = entries.nextElement();
                        String name = entry.getName();
                        if (entry.isDirectory() || name.startsWith("META-INF/")
                                && (name.endsWith(".SF") || name.endsWith(".RSA")
                                || name.endsWith(".DSA"))) continue;
                        if (!written.add(name)) continue;
                        ZipEntry copy = new ZipEntry(entry);
                        copy.setCompressedSize(-1);
                        out.putNextEntry(copy);
                        try (InputStream in = zip.getInputStream(entry)) {
                            copy(in, out);
                        }
                        out.closeEntry();
                    }
                }
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
    }
}
