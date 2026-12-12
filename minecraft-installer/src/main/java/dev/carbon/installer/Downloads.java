package dev.carbon.installer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;

/** Small HTTP helpers shared by the installer. */
final class Downloads {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private Downloads() {}

    static byte[] get(String url) throws IOException, InterruptedException {
        // Content-addressed CDN edges occasionally answer 304 to an
        // unconditional GET, which is meaningless to us because we keep no HTTP
        // cache. Retry those (and 5xx/429) with caching explicitly disabled.
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(5))
                    .header("User-Agent", "Carbon-Launcher/0.1")
                    .GET();
            if (attempt > 0) {
                builder.header("Cache-Control", "no-cache, no-store, max-age=0")
                        .header("Pragma", "no-cache");
            }
            HttpResponse<byte[]> response = HTTP.send(builder.build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            if (status / 100 == 2) {
                return response.body();
            }
            if (status == 304 || status == 429 || status >= 500) {
                last = new IOException("HTTP " + status + " for " + url);
                Thread.sleep(250L * (attempt + 1));
                continue;
            }
            throw new IOException("HTTP " + status + " for " + url);
        }
        throw last == null ? new IOException("gave up downloading " + url) : last;
    }

    static String getString(String url) throws IOException, InterruptedException {
        return new String(get(url), StandardCharsets.UTF_8);
    }

    /**
     * Downloads {@code url} to {@code target} unless a valid cached copy exists.
     * Expected SHA-1 is checked when Mojang provides one.
     */
    static Path download(String url, Path target, String sha1, long size)
            throws IOException, InterruptedException {
        Files.createDirectories(target.getParent());
        if (Files.isRegularFile(target) && target.toFile().length() > 0
                && (size <= 0 || target.toFile().length() == size)
                && (sha1 == null || sha1.isEmpty() || sha1(target).equalsIgnoreCase(sha1))) {
            return target;
        }
        byte[] body = get(url);
        if (size > 0 && body.length != size) {
            throw new IOException("Size mismatch for " + target.getFileName() + ": expected "
                    + size + ", got " + body.length);
        }
        if (sha1 != null && !sha1.isEmpty() && !sha1(body).equalsIgnoreCase(sha1)) {
            throw new IOException("SHA-1 mismatch for " + target.getFileName());
        }
        Path temporary = target.resolveSibling(target.getFileName() + ".part");
        Files.write(temporary, body);
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException noAtomic) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    static String sha1(byte[] bytes) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(bytes);
            StringBuilder text = new StringBuilder(hash.length * 2);
            for (byte b : hash) text.append(String.format("%02x", b & 0xff));
            return text.toString();
        } catch (Exception e) {
            throw new IOException("SHA-1 unavailable", e);
        }
    }

    static String sha1(Path file) throws IOException {
        return sha1(Files.readAllBytes(file));
    }
}
