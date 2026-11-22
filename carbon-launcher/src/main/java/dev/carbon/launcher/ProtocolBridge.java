package dev.carbon.launcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.api.CarbonLogger;
import dev.carbon.hotwire.ServerModProbe;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Starts ViaProxy as a local protocol-translation bridge so a Carbon client can
 * join servers running a different Minecraft version.
 *
 * <p>Carbon does not reimplement the Minecraft wire protocol here — ViaProxy is
 * a purpose-built, GPLv3 translator. Carbon handles discovery, configuration,
 * process lifecycle and pointing the game at the local endpoint.
 */
public final class ProtocolBridge {
    private static final String RELEASES =
            "https://api.github.com/repos/ViaVersion/ViaProxy/releases/latest";
    private static final String USER_AGENT = "Carbon-Launcher/0.1";

    private final CarbonLogger logger;
    private final Path jar;
    private final Path workDirectory;
    private final String targetHost;
    private final int targetPort;
    private final int bindPort;
    private final String backendVersion;
    private final boolean useAccount;
    private Process process;

    public ProtocolBridge(CarbonLogger logger, Path workDirectory, String targetHost, int targetPort,
                          int bindPort, String backendVersion, boolean useAccount) {
        this.logger = logger;
        this.workDirectory = workDirectory;
        this.jar = workDirectory.resolve("ViaProxy.jar");
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.bindPort = bindPort;
        this.backendVersion = backendVersion;
        this.useAccount = useAccount;
    }

    public String address() {
        return "127.0.0.1:" + bindPort;
    }

    /** Downloads ViaProxy if needed and starts it in CLI mode. */
    public void start() throws Exception {
        Files.createDirectories(workDirectory);
        if (!Files.exists(jar) || Files.size(jar) < 1_000_000) download();

        String java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java").toString();
        List<String> command = new ArrayList<>(List.of(java, "-jar", jar.toString(), "cli",
                "--bind-address", "127.0.0.1:" + bindPort,
                "--target-address", targetHost + ":" + targetPort,
                "--auth-method", useAccount ? "ACCOUNT" : "NONE"));
        if (backendVersion != null && !backendVersion.isBlank()
                && !backendVersion.toLowerCase().contains("unknown")) {
            command.add("--target-version");
            command.add(backendVersion);
        }
        logger.info("Starting protocol bridge: " + targetHost + ":" + targetPort
                + " (" + (backendVersion == null ? "auto version" : backendVersion)
                + ") -> " + address());
        process = new ProcessBuilder(command)
                .directory(workDirectory.toFile())
                .redirectErrorStream(true)
                .redirectOutput(workDirectory.resolve("viaproxy.log").toFile())
                .start();
        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "carbon-bridge-shutdown"));

        long deadline = System.currentTimeMillis() + 45_000;
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive()) throw new IllegalStateException("ViaProxy exited; see viaproxy.log");
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", bindPort), 500);
                logger.info("Protocol bridge ready on " + address());
                return;
            } catch (Exception ignored) {
                Thread.sleep(250);
            }
        }
        throw new IllegalStateException("ViaProxy did not open " + address() + " in time; see viaproxy.log");
    }

    public void stop() {
        if (process != null && process.isAlive()) {
            process.destroy();
            logger.info("Stopped protocol bridge");
        }
    }

    private void download() throws Exception {
        HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(RELEASES))
                .header("User-Agent", USER_AGENT).timeout(Duration.ofSeconds(30)).GET().build();
        JsonObject release = JsonParser.parseString(
                http.send(request, HttpResponse.BodyHandlers.ofString()).body()).getAsJsonObject();
        JsonArray assets = release.getAsJsonArray("assets");
        String downloadUrl = null;
        String fallback = null;
        for (var element : assets) {
            JsonObject asset = element.getAsJsonObject();
            String name = asset.get("name").getAsString();
            if (!name.endsWith(".jar")) continue;
            // The +java8 build crashes under Java 21 (Log4j caller lookup),
            // so prefer the standard jar and keep java8 only as a fallback.
            if (name.contains("java8")) fallback = asset.get("browser_download_url").getAsString();
            else if (downloadUrl == null) downloadUrl = asset.get("browser_download_url").getAsString();
        }
        if (downloadUrl == null) downloadUrl = fallback;
        if (downloadUrl == null) throw new IllegalStateException("No ViaProxy jar in latest release");
        logger.info("Downloading ViaProxy (one time, ~50 MB)...");
        Path temporary = workDirectory.resolve("ViaProxy.jar.part");
        HttpResponse<Path> response = http.send(
                HttpRequest.newBuilder(URI.create(downloadUrl)).header("User-Agent", USER_AGENT)
                        .timeout(Duration.ofMinutes(5)).GET().build(),
                HttpResponse.BodyHandlers.ofFile(temporary));
        if (response.statusCode() / 100 != 2) throw new IllegalStateException("ViaProxy download HTTP " + response.statusCode());
        Files.move(temporary, jar, StandardCopyOption.REPLACE_EXISTING);
        logger.info("ViaProxy saved to " + jar);
    }

    /** Splits host:port, defaulting to 25565. */
    public static String[] parseAddress(String value) {
        String address = value.trim();
        int colon = address.lastIndexOf(':');
        if (colon < 0) return new String[]{address, "25565"};
        return new String[]{address.substring(0, colon), address.substring(colon + 1)};
    }

    /** Uses a status ping so the backend version can be passed to ViaProxy explicitly. */
    public static String detectVersion(String host, int port) {
        return new ServerModProbe().probe(host, port).version();
    }
}
