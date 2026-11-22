package dev.carbon.auth;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Microsoft device-code authentication for Minecraft Java Edition.
 *
 * <p>Implements the full chain: Azure AD device code → access token → Xbox Live
 * user token → XSTS token (MINecraft relying party) → Minecraft access token →
 * profile. The resulting token can be passed to the game as {@code --accessToken}
 * together with the profile UUID, enabling real multiplayer and skins.
 */
public final class MicrosoftAuth {
    /**
     * Azure application registered for Xbox Live sign-in (the ID used by
     * Prism Launcher). The old Mojang ID 00000000402b5328 is no longer
     * accepted by the consumers tenant and returns AADSTS700016.
     */
    private static final String CLIENT_ID = "c36a9fb6-4f2a-41ff-90bd-ae7cc92031eb";
    private static final String SCOPE = "XboxLive.SignIn XboxLive.offline_access";
    private static final String TOKEN_URL =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String DEVICE_CODE_URL =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20)).build();
    private final Gson gson = new Gson();

    /** Authenticated session, ready to hand to the game. */
    public record Session(String username, String uuid, String accessToken, String xuid) {
        public String dashedUuid() {
            if (uuid == null || uuid.length() != 32) return uuid;
            return uuid.substring(0, 8) + "-" + uuid.substring(8, 12) + "-"
                    + uuid.substring(12, 16) + "-" + uuid.substring(16, 20) + "-"
                    + uuid.substring(20);
        }
    }

    /**
     * Runs the interactive device-code flow.
     *
     * @param instructions consumer that receives the user code and verification URL
     * @return the authenticated session
     */
    public Session login(Consumer<String> instructions) throws Exception {
        JsonObject device = postForm(DEVICE_CODE_URL, Map.of(
                "client_id", CLIENT_ID,
                "scope", SCOPE,
                "response_type", "device_code"));
        instructions.accept("Go to " + device.get("verification_uri").getAsString()
                + " and enter code " + device.get("user_code").getAsString());

        String deviceCode = device.get("device_code").getAsString();
        int interval = device.has("interval") ? device.get("interval").getAsInt() : 5;
        long deadline = System.currentTimeMillis()
                + device.get("expires_in").getAsInt() * 1000L;

        JsonObject azureToken = null;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(interval * 1000L);
            try {
                azureToken = postForm(TOKEN_URL, Map.of(
                        "grant_type", "urn:ietf:params:oauth:grant-type:device_code",
                        "client_id", CLIENT_ID,
                        "device_code", deviceCode));
                break;
            } catch (AuthException pending) {
                String error = pending.errorCode;
                if (!error.equals("authorization_pending") && !error.equals("slow_down")) {
                    throw pending;
                }
                if (error.equals("slow_down")) interval += 5;
            }
        }
        if (azureToken == null) throw new AuthException("timeout", "Device code expired");

        String azureAccessToken = azureToken.get("access_token").getAsString();
        return authenticateXbox(azureAccessToken);
    }

    /** Exchanges an Azure access token for a Minecraft session. */
    public Session authenticateXbox(String azureAccessToken) throws Exception {
        // 1. Xbox Live user token — RPS ticket flow (device-code access tokens
        //    are not proof-of-possession tokens, so "opt-<token>" will fail).
        JsonObject xbox = postJson("https://user.auth.xboxlive.com/user/authenticate",
                """
                {
                  "Properties": {
                    "AuthMethod": "RPS",
                    "SiteName": "user.auth.xboxlive.com",
                    "RpsTicket": "d=%s"
                  },
                  "RelyingParty": "http://auth.xboxlive.com",
                  "TokenType": "JWT"
                }
                """.formatted(azureAccessToken), Map.of("x-xbl-contract-version", "1"));
        String xboxToken = xbox.get("Token").getAsString();

        // 2. XSTS authorization for Minecraft's relying party.
        JsonObject sts;
        try {
            sts = postJson("https://xsts.auth.xboxlive.com/xsts/authorize",
                    """
                    {
                      "Properties": {
                        "SandboxId": "RETAIL",
                        "UserTokens": ["%s"]
                      },
                      "RelyingParty": "rp://api.minecraftservices.com/",
                      "TokenType": "JWT"
                    }
                    """.formatted(xboxToken), Map.of("x-xbl-contract-version", "1"));
        } catch (AuthException failure) {
            throw new AuthException(failure.errorCode, explainXsts(failure));
        }

        String xstsToken = sts.get("Token").getAsString();
        var claims = sts.getAsJsonObject("DisplayClaims")
                .getAsJsonArray("xui").get(0).getAsJsonObject();
        // "uhs" is the user hash required by the XBL3.0 identity token.
        String userHash = claims.has("uhs")
                ? claims.get("uhs").getAsString() : claims.get("xid").getAsString();
        String xuid = claims.has("xid") ? claims.get("xid").getAsString() : userHash;

        // 3. Minecraft access token.
        JsonObject minecraft = postJson(
                "https://api.minecraftservices.com/authentication/login_with_xbox",
                """
                {"identityToken":"XBL3.0 x=%s;%s"}
                """.formatted(userHash, xstsToken), Map.of());
        if (!minecraft.has("access_token")) {
            throw new AuthException("azure_app_not_permitted",
                    "The Azure app is not permitted to use the Minecraft API: "
                            + minecraft);
        }
        String accessToken = minecraft.get("access_token").getAsString();

        HttpRequest profileRequest = HttpRequest.newBuilder(
                        URI.create("https://api.minecraftservices.com/minecraft/profile"))
                .header("Authorization", "Bearer " + accessToken)
                .timeout(Duration.ofSeconds(30)).GET().build();
        JsonObject profile = gson.fromJson(
                http.send(profileRequest, HttpResponse.BodyHandlers.ofString()).body(),
                JsonObject.class);
        if (profile == null || !profile.has("id")) {
            throw new AuthException("no_profile",
                    "This Microsoft account does not own Minecraft Java Edition");
        }
        return new Session(profile.get("name").getAsString(),
                profile.get("id").getAsString(), accessToken, xuid);
    }

    /** Turns numeric XSTS XErr codes into actionable messages. */
    private static String explainXsts(AuthException failure) {
        String raw = failure.getMessage() == null ? "" : failure.getMessage();
        return switch (failure.errorCode) {
            case "2148916233" -> "This Microsoft account has no Xbox Live profile. "
                    + "Buy Minecraft Java Edition first.";
            case "2148916235" -> "Xbox Live is not available in this country.";
            case "2148916238" -> "This account is underaged and not linked to a family. "
                    + "Set up the account at account.microsoft.com/family.";
            case "2148916236" -> "This account requires proof of age at login.live.com.";
            case "2148916237" -> "This account has reached its Xbox playtime limit.";
            case "2148916227" -> "This account is banned by Xbox.";
            case "2148916229" -> "A guardian has not granted permission to play online.";
            case "2148916234" -> "Accept the Xbox Terms of Service at xbox.com first.";
            default -> raw;
        };
    }

    /** Persists a session so users don't have to log in every launch. */
    public void save(Session session, Path file) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, gson.toJson(session));
    }

    /** Loads a cached session, or returns null if absent/corrupt. */
    public Session load(Path file) {
        try {
            if (!Files.exists(file)) return null;
            return gson.fromJson(Files.readString(file), Session.class);
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Verifies a cached token is still valid; refreshes via device code if not. */
    public boolean valid(Session session) {
        try {
            HttpRequest request = HttpRequest.newBuilder(
                            URI.create("https://api.minecraftservices.com/minecraft/profile"))
                    .header("Authorization", "Bearer " + session.accessToken())
                    .timeout(Duration.ofSeconds(15)).GET().build();
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return status == 200;
        } catch (Exception ignored) {
            return false;
        }
    }

    private JsonObject postForm(String url, Map<String, String> fields) throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        headers.put("Accept", "application/json");
        return post(url, encodeForm(fields), headers);
    }

    private JsonObject postJson(String url, String body, Map<String, String> extraHeaders)
            throws Exception {
        Map<String, String> headers = new LinkedHashMap<>(extraHeaders);
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "application/json");
        return post(url, body, headers);
    }

    private JsonObject post(String url, String body, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(45))
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        headers.forEach(builder::header);
        HttpResponse<String> response = http.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonObject json;
        try {
            json = gson.fromJson(response.body(), JsonObject.class);
        } catch (Exception ignored) {
            json = new JsonObject();
        }
        if (response.statusCode() >= 400) {
            String error = json.has("XErr") ? json.get("XErr").getAsString()
                    : json.has("error") ? json.get("error").getAsString()
                    : "HTTP " + response.statusCode();
            String description = json.has("error_description")
                    ? json.get("error_description").getAsString() : response.body();
            throw new AuthException(error, description);
        }
        if (json == null) throw new AuthException("bad_response", "Empty response from " + url);
        return json;
    }

    private static String encodeForm(Map<String, String> fields) {
        StringBuilder result = new StringBuilder();
        fields.forEach((key, value) -> {
            if (result.length() > 0) result.append('&');
            result.append(encode(key)).append('=').append(encode(value));
        });
        return result.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** Authentication failure carrying the provider's machine-readable error code. */
    public static final class AuthException extends Exception {
        public final String errorCode;

        public AuthException(String errorCode, String message) {
            super(message);
            this.errorCode = errorCode;
        }
    }
}
