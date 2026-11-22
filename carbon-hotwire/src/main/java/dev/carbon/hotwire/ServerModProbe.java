package dev.carbon.hotwire;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads Minecraft's Server List Ping response.
 *
 * <p>The vanilla status packet does not carry a mod list. Some modded servers
 * publish one in {@code modinfo}, {@code mods} or {@code forgeData.mods}; when
 * they do, Hotwire can reconcile against it. Otherwise the probe reports
 * {@code authoritative=false} and Hotwire only adds what it can identify from
 * hints, never removing local mods based on a guess.
 */
public final class ServerModProbe {
    public record Mod(String id, String version) {}

    public record ServerInfo(String address, String version, String motd,
                             List<Mod> mods, boolean authoritative) {
        public String summary() {
            return address + " — Minecraft " + (version.isBlank() ? "?" : version)
                    + " — " + mods.size() + " advertised mod(s)"
                    + (authoritative ? "" : " (unverified)");
        }
    }

    private final Gson gson = new Gson();

    /** Performs a 1.7+ status ping. Never throws for an unreachable server. */
    public ServerInfo probe(String host, int port) {
        String address = host + ":" + port;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5000);
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();

            ByteArrayOutputStream handshake = new ByteArrayOutputStream();
            writeVarInt(handshake, 0);                 // handshake
            writeVarInt(handshake, 765);               // any modern protocol works for status
            writeString(handshake, host);
            writeShort(handshake, port);
            writeVarInt(handshake, 1);                 // STATUS state
            writePacket(out, handshake.toByteArray());

            ByteArrayOutputStream request = new ByteArrayOutputStream();
            writeVarInt(request, 0);
            writePacket(out, request.toByteArray());

            int length = readVarInt(in);
            if (length <= 0 || length > 2_000_000) throw new IOException("Bad status length " + length);
            DataInputStream data = new DataInputStream(in);
            byte[] body = data.readNBytes(length);
            DataInputStream packet = new DataInputStream(new java.io.ByteArrayInputStream(body));
            if (readVarInt(packet) != 0) throw new IOException("Unexpected status packet");
            String json = readString(packet);
            return parse(address, JsonParser.parseString(json).getAsJsonObject());
        } catch (Exception e) {
            return new ServerInfo(address, "", "Unreachable: " + root(e), List.of(), false);
        }
    }

    private ServerInfo parse(String address, JsonObject json) {
        JsonObject versionObject = json.has("version") && json.get("version").isJsonObject()
                ? json.getAsJsonObject("version") : new JsonObject();
        String version = text(versionObject, "name");
        String motd = json.has("description")
                ? plain(json.get("description")) : "";

        List<Mod> mods = new ArrayList<>();
        boolean authoritative = false;

        // Forge/FML servers sometimes publish modinfo in the status response.
        if (json.has("modinfo") && json.get("modinfo").isJsonObject()) {
            JsonObject info = json.getAsJsonObject("modinfo");
            String type = text(info, "type");
            readMods(info.get("modList"), mods);
            authoritative = !mods.isEmpty() && (type.isBlank() || type.equalsIgnoreCase("FML"));
        }
        readMods(json.get("mods"), mods);
        if (json.has("forgeData") && json.get("forgeData").isJsonObject()) {
            readMods(json.getAsJsonObject("forgeData").get("mods"), mods);
        }
        return new ServerInfo(address, version, motd, List.copyOf(mods), authoritative);
    }

    private static void readMods(JsonElement element, List<Mod> target) {
        if (element == null || !element.isJsonArray()) return;
        for (JsonElement item : element.getAsJsonArray()) {
            if (!item.isJsonObject()) continue;
            JsonObject object = item.getAsJsonObject();
            String id = text(object, "modid");
            if (id.isBlank()) id = text(object, "id");
            if (id.isBlank()) id = text(object, "project_id");
            if (id.isBlank()) continue;
            String modId = id;
            String modVersion = text(object, "version");
            if (target.stream().noneMatch(mod -> mod.id().equalsIgnoreCase(modId))) {
                target.add(new Mod(modId, modVersion));
            }
        }
    }

    private static String plain(JsonElement element) {
        if (element.isJsonPrimitive()) return element.getAsString();
        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            StringBuilder builder = new StringBuilder();
            if (object.has("text")) builder.append(text(object, "text"));
            if (object.has("extra")) {
                for (JsonElement extra : object.getAsJsonArray("extra")) builder.append(plain(extra));
            }
            return builder.toString();
        }
        return "";
    }

    private static String text(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : "";
    }

    private static String root(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }

    private static void writePacket(OutputStream out, byte[] body) throws IOException {
        ByteArrayOutputStream packet = new ByteArrayOutputStream();
        writeVarInt(packet, body.length);
        packet.write(body);
        out.write(packet.toByteArray());
        out.flush();
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        int remaining = value;
        do {
            int next = remaining & 0x7F;
            remaining >>>= 7;
            if (remaining != 0) next |= 0x80;
            out.write(next);
        } while (remaining != 0);
    }

    private static void writeString(ByteArrayOutputStream out, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.writeBytes(bytes);
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }

    private static int readVarInt(InputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int next = in.read();
            if (next < 0) throw new IOException("Unexpected end of status stream");
            value |= (next & 0x7F) << shift;
            if ((next & 0x80) == 0) return value;
        }
        throw new IOException("VarInt too long");
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int next = in.readUnsignedByte();
            value |= (next & 0x7F) << shift;
            if ((next & 0x80) == 0) return value;
        }
        throw new IOException("VarInt too long");
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = readVarInt(in);
        if (length < 0 || length > 2_000_000) throw new IOException("Bad string length " + length);
        return new String(in.readNBytes(length), StandardCharsets.UTF_8);
    }
}
