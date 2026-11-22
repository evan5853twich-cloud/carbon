package dev.carbon.launcher;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.api.CarbonLogger;
import dev.carbon.auth.MicrosoftAuth;
import dev.carbon.fiber.ServerModProbe;
import dev.carbon.fiber.ServerModProbe.ServerInfo;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    /** Used only when a server status response has no numeric version to translate to. */
    public static final String FALLBACK_BACKEND_VERSION = "1.21.11";

    private final CarbonLogger logger;
    private final Path jar;
    private final Path workDirectory;
    private final String targetHost;
    private final int targetPort;
    private final int bindPort;
    private final String backendVersion;
    private final boolean useAccount;
    private final MicrosoftAuth.Session session;
    private Process process;

    public ProtocolBridge(CarbonLogger logger, Path workDirectory, String targetHost, int targetPort,
                          int bindPort, String backendVersion, boolean useAccount) {
        this(logger, workDirectory, targetHost, targetPort, bindPort, backendVersion, useAccount, null);
    }

    public ProtocolBridge(CarbonLogger logger, Path workDirectory, String targetHost, int targetPort,
                          int bindPort, String backendVersion, boolean useAccount,
                          MicrosoftAuth.Session session) {
        this.logger = logger;
        this.workDirectory = workDirectory.toAbsolutePath().normalize();
        this.jar = this.workDirectory.resolve("ViaProxy.jar");
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.bindPort = bindPort;
        this.backendVersion = backendVersion;
        this.useAccount = useAccount;
        this.session = session;
    }

    public String address() {
        return "127.0.0.1:" + bindPort;
    }

    /** Downloads ViaProxy if needed and starts it in CLI mode. */
    public void start() throws Exception {
        Files.createDirectories(workDirectory);
        if (!Files.exists(jar) || Files.size(jar) < 1_000_000) download();
        if (useAccount && session != null) provisionAccount(session);

        String java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java").toString();
        List<String> command = new ArrayList<>(List.of(java, "-jar", jar.toString(), "cli",
                "--bind-address", "127.0.0.1:" + bindPort,
                "--target-address", targetHost + ":" + targetPort));
        if (useAccount) {
            command.add("--auth-method");
            command.add("ACCOUNT");
            command.add("--minecraft-account-index");
            command.add("0");
        } else {
            command.add("--auth-method");
            command.add("NONE");
        }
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

    /**
     * Writes the Carbon Microsoft session into ViaProxy's account store. This is
     * deliberately minimal: ViaProxy only needs a usable Minecraft token and
     * profile to authenticate to online-mode backend servers. Existing accounts
     * are preserved, but this session is placed at index 0.
     */
    private void provisionAccount(MicrosoftAuth.Session session) throws Exception {
        Path saves = workDirectory.resolve("saves.json");
        JsonObject root;
        try {
            root = Files.exists(saves) && Files.size(saves) > 0
                    ? JsonParser.parseString(Files.readString(saves)).getAsJsonObject()
                    : new JsonObject();
        } catch (Exception e) {
            logger.warn("Could not read ViaProxy accounts; recreating: " + e.getMessage());
            root = new JsonObject();
        }

        JsonArray accounts = root.has("accountsV4") && root.get("accountsV4").isJsonArray()
                ? root.getAsJsonArray("accountsV4") : new JsonArray();
        String uuid = session.dashedUuid();
        for (Iterator<?> it = accounts.iterator(); it.hasNext(); ) {
            JsonObject existing = (JsonObject) it.next();
            JsonObject profile = existing.has("minecraftProfile") && existing.get("minecraftProfile").isJsonObject()
                    ? existing.getAsJsonObject("minecraftProfile") : null;
            if (profile != null && uuid.equalsIgnoreCase(text(profile, "id"))) it.remove();
        }

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair deviceKeyPair = generator.generateKeyPair();
        long expiry = System.currentTimeMillis() + 86_400_000L;

        JsonObject account = new JsonObject();
        account.addProperty("_saveVersion", 1);
        account.addProperty("accountType", "net.raphimc.viaproxy.saves.impl.accounts.MicrosoftAccount");

        JsonObject application = new JsonObject();
        application.addProperty("_saveVersion", 1);
        application.addProperty("clientId", "0000000000000000");
        application.addProperty("scope", "XboxLive.signin");
        application.addProperty("environment", "LIVE");
        account.add("msaApplicationConfig", application);

        account.addProperty("deviceType", "Android");
        JsonObject keys = new JsonObject();
        keys.addProperty("algorithm", "RSA");
        keys.addProperty("publicKey", Base64.getEncoder().encodeToString(deviceKeyPair.getPublic().getEncoded()));
        keys.addProperty("privateKey", Base64.getEncoder().encodeToString(deviceKeyPair.getPrivate().getEncoded()));
        account.add("deviceKeyPair", keys);
        account.addProperty("deviceId", UUID.randomUUID().toString());

        JsonObject msaToken = new JsonObject();
        msaToken.addProperty("_saveVersion", 1);
        msaToken.addProperty("expireTimeMs", expiry);
        msaToken.addProperty("accessToken", "carbon-session");
        msaToken.addProperty("refreshToken", "carbon-session");
        account.add("msaToken", msaToken);

        JsonObject minecraftToken = new JsonObject();
        minecraftToken.addProperty("_saveVersion", 1);
        minecraftToken.addProperty("expireTimeMs", expiry);
        minecraftToken.addProperty("type", "Bearer");
        minecraftToken.addProperty("token", session.accessToken());
        account.add("minecraftToken", minecraftToken);

        JsonObject minecraftProfile = new JsonObject();
        minecraftProfile.addProperty("_saveVersion", 1);
        minecraftProfile.addProperty("id", uuid);
        minecraftProfile.addProperty("name", session.username());
        account.add("minecraftProfile", minecraftProfile);

        JsonArray provisioned = new JsonArray();
        provisioned.add(account);
        for (var existing : accounts) provisioned.add(existing);
        root.add("accountsV4", provisioned);
        if (!root.has("ui") || !root.get("ui").isJsonObject()) root.add("ui", new JsonObject());
        Files.writeString(saves, new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n");
        logger.info("Provisioned ViaProxy account for " + session.username());
    }

    /** True when a status ping does not identify a version this client can join. */
    public static boolean needsTranslation(ServerInfo info, String clientVersion) {
        String advertised = info.version() == null ? "" : info.version();
        String reason = info.motd() == null ? "" : info.motd();
        if (advertised.toLowerCase().contains("unreachable")
                || reason.toLowerCase().contains("unreachable")) return false;

        Matcher versions = Pattern.compile("\\d+(?:\\.\\d+)+").matcher(advertised);
        boolean found = false;
        while (versions.find()) {
            found = true;
            String candidate = versions.group();
            if (candidate.equals(clientVersion) || clientVersion.startsWith(candidate + ".")) return false;
        }
        return !found;
    }

    private static String text(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : "";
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
        return normalizeBackendVersion(new ServerModProbe().probe(host, port).version());
    }

    /** Extracts a usable ViaProxy target version from a server's status text. */
    public static String normalizeBackendVersion(String advertised) {
        Matcher version = Pattern.compile("\\d+(?:\\.\\d+)+").matcher(advertised == null ? "" : advertised);
        return version.find() ? version.group() : FALLBACK_BACKEND_VERSION;
    }
}
