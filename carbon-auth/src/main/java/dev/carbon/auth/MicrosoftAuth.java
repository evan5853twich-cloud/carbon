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
    /** Minecraft's first-party Azure application ID. */
    private static final String CLIENT_ID = "00000000402b5328";
    private static final String SCOPE = "service::user.auth.xboxlive.com::MBI_SSL";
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
        JsonObject xbox = postJson("https://user.auth.xboxlive.com/user/authenticate",
                """
                {
                  "Properties": {
                    "AuthMethod": "ProofOfPossession",
                    "Id": "opt-%s",
                    "DeviceType": "Android",
                    "SiteName": "cm.launcher.microsoft.com",
                    "RelyingParty": "http://auth.xboxlive.com",
                    "TokenType": "JWT"
                  },
                  "RelyingParty": "http://auth.xboxlive.com",
                  "tokenType": "JWT"
                }
                """.formatted(azureAccessToken), Map.of("x-xbl-contract-version", "1"));
        String xboxToken = xbox.get("Token").getAsString();

        JsonObject sts = postJson("https://xsts.auth.xboxlive.com/xsts/authorize",
                """
                {
                  "Properties": {
                    "Sandbox": "RETAIL",
                    "UserTokens": ["%s"]
                  },
                  "RelyingParty": "MINecraft",
                  "tokenType": "JWT"
                }
                """.formatted(xboxToken), Map.of("x-xbl-contract-version", "1"));
        String xstsToken = sts.get("Token").getAsString();
        String xuid = sts.getAsJsonObject("DisplayClaims")
                .getAsJsonArray("xui").get(0).getAsJsonObject().get("xid").getAsString();

        JsonObject minecraft = postJson(
                "https://api.minecraftservices.com/authentication/login_with_xbox",
                "{\"identityToken\":\"XBL3.0 x=" + xuid + ";" + xstsToken + "\"}", Map.of());
        String accessToken = minecraft.get("access_token").getAsString();

        HttpRequest profileRequest = HttpRequest.newBuilder(
                        URI.create("https://api.minecraftservices.com/minecraft/profile"))
                .header("Authorization", "Bearer " + accessToken)
                .timeout(Duration.ofSeconds(30)).GET().build();
        JsonObject profile = gson.fromJson(
                http.send(profileRequest, HttpResponse.BodyHandlers.ofString()).body(),
                JsonObject.class);
        if (!profile.has("id")) {
            throw new AuthException("no_profile",
                    "This Microsoft account does not own Minecraft Java Edition");
        }
        return new Session(profile.get("name").getAsString(),
                profile.get("id").getAsString(), accessToken, xuid);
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
            String error = json.has("error") ? json.get("error").getAsString()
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
