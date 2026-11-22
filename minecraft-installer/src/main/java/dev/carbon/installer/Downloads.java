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
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(5))
                .header("User-Agent", "Carbon-Launcher/0.1")
                .GET()
                .build();
        HttpResponse<byte[]> response = HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() / 100 != 2) {
            throw new IOException("HTTP " + response.statusCode() + " for " + url);
        }
        return response.body();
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
