package dev.carbon.ingame;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.api.CarbonLogger;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal, server-agnostic client-side modded-server configuration handshake.
 *
 * <p>NeoForge 21.1.x negotiates custom channels in CONFIGURATION, then waits for
 * a reply to every task payload it sends. A vanilla client never replies, so the
 * server disconnects with "you are not running NeoForge". Fiber answers the
 * handshake payloads with the smallest valid bodies and acknowledges the
 * validation tasks. If a server reports required channels that Fiber does not
 * know yet, Fiber learns the exact version/flow from the server's own failure
 * payload, saves it in a shared cache, and reconnects. No per-server config is
 * required.
 *
 * <p>Fabric API 1.21.1 uses a shorter handshake: the server advertises its
 * configuration channels with {@code minecraft:register} and a sentinel ping.
 * Fiber replies with the channels it can actually answer, negotiates the common
 * {@code c:version}/{@code c:register} tasks, and leaves Fabric registry sync
 * unadvertised so a vanilla client can finish CONFIGURATION.
 *
 * <p>This is handshake emulation only: it does not provide mod APIs, registry
 * contents, configs, or runtime compatibility with the server's mods.
 *
 * <p>Loaded by the game classloader (see GameClassLoader) so it can reference
 * mapped Minecraft types directly.
 */
public final class FiberHandshakeBootstrap {
    private static final CarbonLogger LOG = CarbonLogger.of("Fiber/Handshake");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CHANNEL_CACHE = Path.of(System.getProperty("user.dir"), "fiber-neoforge-channels.json");
    private static final int MAX_AUTO_RECONNECTS = 8;
    private static final int BAD_PACKETS_PING_SENTINEL = -1160460543;
    private static final int FABRIC_PING_SENTINEL = 0xFAB71C;

    /** Which modded-server handshake this connection is speaking. */
    private enum Loader { UNKNOWN, NEOFORGE, FABRIC }

    private static volatile Loader loader = Loader.UNKNOWN;
    private static int reconnectAttempts = 0;
    private static final java.util.concurrent.atomic.AtomicBoolean RECONNECT_SCHEDULED =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static volatile boolean autoReconnect = Boolean.getBoolean("carbon.fiber.autoReconnect");

    private static final Pattern MISSING_ON_CLIENT = Pattern.compile(
            "failure\\.missing\\.server\\.client");
    private static final Pattern VERSION_MISMATCH = Pattern.compile(
            "failure\\.version\\.mismatch\",with:\\[\"([^\"]*)\",\"([^\"]*)\"\\]");
    private static final Pattern FLOW_CLIENT_MISSING = Pattern.compile(
            "failure\\.flow\\.client\\.missing\",with:\\[\"([A-Z]+)\"\\]");
    private static final Pattern FLOW_CLIENT_MISMATCH = Pattern.compile(
            "failure\\.flow\\.client\\.mismatch\",with:\\[\"([A-Z]+)\",\"([A-Z]+)\"\\]");
    private static final Pattern FLOW_SERVER_MISSING = Pattern.compile(
            "failure\\.flow\\.server\\.missing\",with:\\[\"([A-Z]+)\"\\]");
    private static final Pattern FLOW_SERVER_MISMATCH = Pattern.compile(
            "failure\\.flow\\.server\\.mismatch\",with:\\[\"([A-Z]+)\",\"([A-Z]+)\"\\]");

    /** A generic custom payload: ID is supplied by the Type, body is raw bytes. */
    public static final class Payload implements CustomPacketPayload {
        private final Type<Payload> type;
        private final byte[] body;

        public Payload(Type<Payload> type, byte[] body) {
            this.type = type;
            this.body = body;
        }

        @Override
        public Type<Payload> type() {
            return type;
        }

        public byte[] body() {
            return body;
        }
    }

    private record Channel(String id, int protocol, String version, Integer flow, boolean optional) {}
    private record Failure(String id, String version, String flow, boolean missing) {}

    private static final Channel[] BUILT_IN = concatChannels(new Channel[]{
            new Channel("neoforge:extensible_enum_data", 4, "1", 1, true),
            new Channel("neoforge:extensible_enum_ack", 4, "1", 0, true),
            new Channel("neoforge:feature_flags", 4, "1", 1, true),
            new Channel("neoforge:feature_flags_ack", 4, "1", 0, true),
            new Channel("neoforge:known_registry_data_maps", 4, "1", 1, true),
            new Channel("neoforge:known_registry_data_maps_reply", 4, "1", 0, true),
            new Channel("neoforge:modded_network_setup_failed", 4, "1", 1, true),
            // Bad Packets advertises this channel through minecraft:register, not
            // through the NeoForge registry. Marking it optional here is harmless on
            // servers that do not use it.
            new Channel("badpackets:channel_sync", 4, "1", null, true),
            new Channel("badpackets:channel_sync", 1, "1", null, true)
    },
            // Built-in compatibility catalog for common server libraries. "Missing"
            // failures do not carry version/flow values, so these known shapes let
            // negotiation complete; authoritative values are cached from neoforge:network.
            known("backpacked:play/sync_backpacks", "1", PacketFlow.CLIENTBOUND),
            known("glitchcore:sync_config", "glitchcore", null),
            known("rechiseled:main", "1", null),
            known("owo:handshake", "1.0.0", null),
            known("owo:handshake_off", "1.0.0", PacketFlow.CLIENTBOUND),
            known("backpacked:play/ack", "1", PacketFlow.SERVERBOUND)
    );

    private static Channel[] concatChannels(Channel[] first, Channel[]... groups) {
        int size = first.length;
        for (Channel[] group : groups) size += group.length;
        Channel[] result = new Channel[size];
        int index = 0;
        System.arraycopy(first, 0, result, index, first.length);
        index += first.length;
        for (Channel[] group : groups) {
            System.arraycopy(group, 0, result, index, group.length);
            index += group.length;
        }
        return result;
    }

    private static Channel[] known(String id, String version, PacketFlow flow) {
        Integer ordinal = flow == null ? null : flow.ordinal();
        return new Channel[]{
                new Channel(id, ConnectionProtocol.CONFIGURATION.ordinal(), version, ordinal, true),
                new Channel(id, ConnectionProtocol.PLAY.ordinal(), version, ordinal, true)
        };
    }

    private static final Set<String> INITIAL_VANILLA_CHANNELS = Set.of(
            "minecraft:register",
            "minecraft:unregister",
            "neoforge:register",
            "neoforge:network",
            "neoforge:modded_network_setup_failed");

    /**
     * Channels Fiber can actually answer on a Fabric server. Registry sync is
     * deliberately omitted: Fabric skips that task when the client does not
     * advertise {@code fabric:registry/sync/direct}.
     */
    private static final Set<String> FABRIC_REGISTER_CHANNELS = Set.of(
            "minecraft:register",
            "c:version",
            "c:register");

    private static final Map<String, CustomPacketPayload.Type<Payload>> TYPES = new LinkedHashMap<>();
    private static final List<CustomPacketPayload.TypeAndCodec<FriendlyByteBuf, Payload>> CODECS = new ArrayList<>();

    static {
        for (String id : List.of(
                "neoforge:register",
                "neoforge:network",
                "minecraft:register",
                "neoforge:modded_network_setup_failed",
                "neoforge:extensible_enum_data",
                "neoforge:extensible_enum_ack",
                "neoforge:feature_flags",
                "neoforge:feature_flags_ack",
                "neoforge:known_registry_data_maps",
                "neoforge:known_registry_data_maps_reply",
                "neoforge:frozen_registry_sync_completed",
                "minecraft:unregister",
                "c:version",
                "c:register",
                "fabric:registry/sync/direct",
                "fabric:registry/sync/complete",
                "badpackets:channel_sync",
                "glitchcore:sync_config",
                "rechiseled:main",
                "owo:handshake",
                "owo:handshake_off",
                "backpacked:play/sync_backpacks",
                "backpacked:play/ack")) {
            register(id);
        }
        // Cache entries need a codec too: otherwise a mod's configuration task
        // arrives as an unknown payload and Fiber cannot answer it.
        for (Channel channel : cachedChannels()) ensureCodec(channel.id());
    }

    private FiberHandshakeBootstrap() {}

    private static synchronized void ensureCodec(String id) {
        if (TYPES.containsKey(id)) return;
        int colon = id.indexOf(':');
        if (colon <= 0 || colon == id.length() - 1) return;
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(
                id.substring(0, colon), id.substring(colon + 1));
        CustomPacketPayload.Type<Payload> type = new CustomPacketPayload.Type<>(location);
        StreamCodec<FriendlyByteBuf, Payload> codec = rawCodec(type);
        TYPES.put(id, type);
        CODECS.add(new CustomPacketPayload.TypeAndCodec<>(type, codec));
    }

    private static void register(String id) {
        ensureCodec(id);
    }

    private static StreamCodec<FriendlyByteBuf, Payload> rawCodec(CustomPacketPayload.Type<Payload> type) {
        return StreamCodec.of(
                (buffer, payload) -> buffer.writeBytes(payload.body()),
                buffer -> {
                    byte[] body = new byte[buffer.readableBytes()];
                    buffer.readBytes(body);
                    return new Payload(type, body);
                });
    }

    /** Called from an ASM patch at the start of CustomPacketPayload.codec(...). */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static List<?> withCodecs(List<?> original) {
        List<CustomPacketPayload.TypeAndCodec<FriendlyByteBuf, Payload>> snapshot;
        synchronized (CODECS) {
            snapshot = new ArrayList<>(CODECS);
        }
        LOG.info("Fiber custom payload codecs ready (" + snapshot.size() + " handshake payloads)");
        List<Object> result = new ArrayList<>(original);
        result.addAll(snapshot);
        return result;
    }

    /**
     * Bad Packets finishes its configuration task when the client echoes
     * badpackets:channel_sync, and uses this sentinel ping to tell a real Bad
     * Packets client to suppress the vanilla pong. Vanilla must do the same;
     * otherwise the pong finishes the task early and the echo finishes it a
     * second time while another mod's task is active. Fabric API uses the same
     * trick: its register reply is what continues CONFIGURATION, so a vanilla
     * pong would make the server treat us as a vanilla client.
     */
    public static boolean shouldIgnorePing(ClientboundPingPacket packet) {
        return packet.getId() == BAD_PACKETS_PING_SENTINEL || packet.getId() == FABRIC_PING_SENTINEL;
    }

    /** Diagnostic hook for vanilla CONFIGURATION packet stages. */
    public static void trace(String stage) {
        LOG.info(stage);
    }

    /** Diagnostic hook for outbound packet stages. */
    public static void tracePacket(Object packet) {
        if (packet == null) return;
        LOG.info("Outbound packet " + packet.getClass().getSimpleName());
    }

    /** Diagnostic hook for inbound CONFIGURATION packet stages. */
    public static void traceInbound(String stage, Object packet) {
        if (packet == null) return;
        if (packet instanceof ClientboundPingPacket ping) {
            LOG.info(stage + " id=" + ping.getId());
        } else if (packet instanceof ClientboundKeepAlivePacket keepAlive) {
            LOG.info(stage + " id=" + keepAlive.getId());
        } else {
            LOG.info(stage + " " + packet.getClass().getSimpleName());
        }
    }

    /** Diagnostic hook for deferred packet flushing during CONFIGURATION. */
    public static void traceDeferred(List<?> deferred) {
        if (deferred == null || deferred.isEmpty()) return;
        LOG.info("Deferred packets: " + deferred.size());
    }

    /** Called from an ASM patch at the start of the common packet handler. */
    public static void onCustomPayloadPacket(ClientboundCustomPayloadPacket packet) {
        LOG.info("Custom payload packet " + packet.payload().type().id()
                + " (" + packet.payload().getClass().getSimpleName() + ")");
        if (packet.payload() instanceof Payload fiber
                && fiber.type().id().toString().equals("neoforge:modded_network_setup_failed")) {
            List<Failure> failures = parseFailures(fiber.body());
            LOG.warn("Channel negotiation failed for: " + failures.stream().map(Failure::id).toList());
            // This payload arrives on the network thread and the client disconnects
            // before the configuration handler runs, so learning must happen here.
            if (learnFromFailures(fiber.body())) {
                reconnect();
            }
            try {
                List<String> lines = failures.stream()
                        .map(failure -> failure.id()
                                + " -> version=" + failure.version()
                                + ", flow=" + failure.flow()
                                + (failure.missing() ? ", missing" : ""))
                        .toList();
                Files.writeString(Path.of(System.getProperty("user.dir"),
                        "fiber-neoforge-missing-channels.txt"), String.join("\n", lines));
            } catch (Exception e) {
                LOG.warn("Could not write missing-channel list: " + e.getMessage());
            }
        }
    }

    /** Called from an ASM patch at the start of the common disconnect handler. */
    public static void onDisconnect(ClientCommonPacketListenerImpl listener, DisconnectionDetails details) {
        loader = Loader.UNKNOWN;
        // Only retry the launcher's quick-play target. Once PLAY is reached the
        // listener becomes ClientPacketListener, and manual disconnects are left alone.
        if (!autoReconnect || listener instanceof ClientPacketListener) return;
        // scheduleReconnect() already falls back to the launcher's quick-play
        // target when getCurrentServer() is null during CONFIGURATION.
        LOG.info("Connection lost before PLAY; retrying in 15 seconds");
        scheduleReconnect(15_000L);
    }

    /** Called from an ASM patch at the start of the configuration payload handler. */
    public static void onCustomPayload(CustomPacketPayload payload, ClientCommonPacketListenerImpl listener) {
        LOG.info("Configuration payload " + payload.type().id());
        if (!(payload instanceof Payload fiber)) return;
        String id = fiber.type().id().toString();
        LOG.info("Handshake payload " + id + " (" + fiber.body().length + " bytes)");
        detectLoader(id, fiber.body());
        try {
            switch (id) {
                // NeoForge path. Leave this byte-for-byte compatible with the
                // live-verified handshake.
                case "neoforge:register" -> send(listener, "neoforge:register", queryBody());
                case "neoforge:network" -> {
                    learnFromNegotiatedNetwork(fiber.body());
                    send(listener, "minecraft:register", minecraftRegisterBody());
                }
                case "neoforge:extensible_enum_data" ->
                        send(listener, "neoforge:extensible_enum_ack", new byte[0]);
                case "neoforge:feature_flags" ->
                        send(listener, "neoforge:feature_flags_ack", new byte[0]);
                case "neoforge:known_registry_data_maps" ->
                        send(listener, "neoforge:known_registry_data_maps_reply", new byte[]{0});
                case "neoforge:frozen_registry_sync_completed" ->
                        send(listener, "neoforge:frozen_registry_sync_completed", new byte[0]);
                // Bad Packets waits for the client to echo its initial channel-sync body
                // before its configuration task finishes. SINGLE updates (0) need no reply.
                case "badpackets:channel_sync" -> {
                    if (fiber.body().length > 0 && fiber.body()[0] == 1) {
                        send(listener, "badpackets:channel_sync", fiber.body());
                    }
                }
                // Framework-based mods (Backpacked) send a configuration task and wait for
                // an empty ack on the sibling /ack channel before finishing CONFIGURATION.
                case "backpacked:play/sync_backpacks" -> send(listener, "backpacked:play/ack", new byte[0]);
                case "neoforge:modded_network_setup_failed" ->
                        LOG.warn("Channel negotiation failed: " + preview(fiber.body()));

                // Fabric path. Fabric API continues CONFIGURATION on the first
                // minecraft:register reply, so only answer when detection found
                // Fabric; NeoForge's identically named packet must stay silent.
                case "minecraft:register" -> {
                    if (loader == Loader.FABRIC) {
                        send(listener, "minecraft:register", fabricRegisterBody());
                    }
                }
                case "c:version" -> {
                    if (loader == Loader.FABRIC) {
                        send(listener, "c:version", commonVersionBody(fiber.body()));
                    }
                }
                case "c:register" -> {
                    if (loader == Loader.FABRIC) {
                        send(listener, "c:register", commonRegisterBody(fiber.body()));
                    }
                }
                // Normally not sent because Fiber does not advertise this channel.
                // Answer anyway if a mod ignores Fabric's canSend() check.
                case "fabric:registry/sync/direct" -> {
                    if (loader == Loader.FABRIC && fiber.body().length == 0) {
                        send(listener, "fabric:registry/sync/complete", new byte[0]);
                    }
                }
                default -> { }
            }
        } catch (Exception e) {
            LOG.warn("Could not answer " + id + ": " + e);
        }
    }

    /**
     * NeoForge announces itself with neoforge:* IDs. Fabric API's initial
     * configuration register contains c:version/c:register (or fabric:* IDs),
     * which is enough to choose the reply shape before the server waits for it.
     */
    private static void detectLoader(String id, byte[] body) {
        if (id.startsWith("neoforge:")) {
            loader = Loader.NEOFORGE;
            return;
        }
        if (!id.equals("minecraft:register") || loader == Loader.NEOFORGE) return;
        String channels = new String(body, StandardCharsets.UTF_8);
        if (channels.contains("neoforge:register") || channels.contains("neoforge:network")) {
            loader = Loader.NEOFORGE;
        } else if (channels.contains("fabric:") || channels.contains("c:version")
                || channels.contains("c:register")) {
            loader = Loader.FABRIC;
            LOG.info("Detected Fabric API configuration handshake");
        }
    }

    private static void send(ClientCommonPacketListenerImpl listener, String id, byte[] body) {
        CustomPacketPayload.Type<Payload> type = TYPES.get(id);
        if (type == null) {
            LOG.warn("No codec registered for outbound " + id);
            return;
        }
        listener.send(new ServerboundCustomPayloadPacket(new Payload(type, body)));
        LOG.info("Sent " + id + " (" + body.length + " bytes)");
    }

    /** Client -> server channel advertisement for the initial neoforge:register query. */
    private static byte[] queryBody() throws IOException {
        List<Channel> channels = new ArrayList<>(List.of(BUILT_IN));
        channels.addAll(cachedChannels());

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        Map<Integer, List<Channel>> byProtocol = new LinkedHashMap<>();
        for (Channel channel : channels) {
            byProtocol.computeIfAbsent(channel.protocol(), ignored -> new ArrayList<>()).add(channel);
        }
        writeVarInt(out, byProtocol.size());
        for (Map.Entry<Integer, List<Channel>> entry : byProtocol.entrySet()) {
            writeVarInt(out, entry.getKey());
            writeVarInt(out, entry.getValue().size());
            for (Channel channel : entry.getValue()) {
                writeUtf(out, channel.id());
                writeUtf(out, channel.version());
                out.writeBoolean(channel.flow() != null);
                if (channel.flow() != null) writeVarInt(out, channel.flow());
                out.writeBoolean(channel.optional());
            }
        }
        byte[] body = bytes.toByteArray();
        LOG.info("Built NeoForge channel query: " + channels.size() + " channels, " + body.length + " bytes");
        return body;
    }

    /** Vanilla minecraft:register body: NUL-delimited channel names, no length prefix. */
    private static byte[] minecraftRegisterBody() {
        Set<String> ids = new LinkedHashSet<>(INITIAL_VANILLA_CHANNELS);
        for (Channel channel : BUILT_IN) ids.add(channel.id());
        for (Channel channel : cachedChannels()) ids.add(channel.id());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (String id : ids) {
            bytes.writeBytes(id.getBytes(StandardCharsets.UTF_8));
            bytes.write(0);
        }
        byte[] body = bytes.toByteArray();
        LOG.info("Sent minecraft:register with " + ids.size() + " channels");
        return body;
    }

    /**
     * Fabric's RegistrationPayload writes channel names separated by NUL bytes,
     * with no trailing NUL. Advertise only channels Fiber can answer; this also
     * keeps Fabric registry sync out of CONFIGURATION.
     */
    private static byte[] fabricRegisterBody() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        boolean first = true;
        for (String id : FABRIC_REGISTER_CHANNELS) {
            if (!first) bytes.write(0);
            bytes.writeBytes(id.getBytes(StandardCharsets.UTF_8));
            first = false;
        }
        byte[] body = bytes.toByteArray();
        LOG.info("Sent Fabric minecraft:register with " + FABRIC_REGISTER_CHANNELS.size() + " channels");
        return body;
    }

    /** CommonVersionPayload: a varint-length int array containing supported versions. */
    private static byte[] commonVersionBody(byte[] serverBody) {
        try {
            int[] offered = new FriendlyByteBuf(Unpooled.wrappedBuffer(serverBody)).readVarIntArray();
            for (int version : offered) {
                if (version == 1) {
                    FriendlyByteBuf out = new FriendlyByteBuf(Unpooled.buffer());
                    out.writeVarIntArray(new int[]{1});
                    return drain(out);
                }
            }
            LOG.warn("Fabric server offered no supported c:version; answering 1 anyway");
        } catch (Exception e) {
            LOG.warn("Could not read c:version body: " + e.getMessage());
        }
        FriendlyByteBuf out = new FriendlyByteBuf(Unpooled.buffer());
        out.writeVarIntArray(new int[]{1});
        return drain(out);
    }

    /** CommonRegisterPayload: version, phase, then a varint-length ID collection. */
    private static byte[] commonRegisterBody(byte[] serverBody) {
        int version = 1;
        String phase = "play";
        try {
            FriendlyByteBuf in = new FriendlyByteBuf(Unpooled.wrappedBuffer(serverBody));
            version = in.readVarInt();
            phase = in.readUtf();
        } catch (Exception e) {
            LOG.warn("Could not read c:register body; replying with version 1/play: " + e.getMessage());
        }
        FriendlyByteBuf out = new FriendlyByteBuf(Unpooled.buffer());
        out.writeVarInt(version);
        out.writeUtf(phase);
        // Vanilla has no Fabric client play receivers to advertise.
        out.writeVarInt(0);
        LOG.info("Sent Fabric c:register version=" + version + ", phase=" + phase);
        return drain(out);
    }

    private static byte[] drain(FriendlyByteBuf buffer) {
        byte[] body = new byte[buffer.readableBytes()];
        buffer.readBytes(body);
        buffer.release();
        return body;
    }

    /**
     * Shared, auto-generated cache of channel requirements learned from servers.
     * Extra entries are always optional, so channels that a different server does
     * not have are simply dropped by NeoForge's negotiation.
     */
    private static List<Channel> cachedChannels() {
        JsonObject root = readCache();
        List<Channel> result = new ArrayList<>();
        JsonArray channels = root.has("channels") && root.get("channels").isJsonArray()
                ? root.getAsJsonArray("channels") : new JsonArray();
        for (var element : channels) {
            if (!element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String id = string(item, "id", "");
            if (id.isEmpty()) continue;
            String version = string(item, "version", "");
            String flow = string(item, "flow", "NONE");
            boolean optional = !item.has("optional") || item.get("optional").getAsBoolean();
            String protocol = string(item, "protocol", "BOTH");
            List<Integer> protocols = switch (protocol.toUpperCase()) {
                case "PLAY" -> List.of(ConnectionProtocol.PLAY.ordinal());
                case "CONFIGURATION" -> List.of(ConnectionProtocol.CONFIGURATION.ordinal());
                default -> List.of(ConnectionProtocol.CONFIGURATION.ordinal(), ConnectionProtocol.PLAY.ordinal());
            };
            Integer flowOrdinal = "NONE".equalsIgnoreCase(flow) ? null
                    : "SERVERBOUND".equalsIgnoreCase(flow)
                            ? PacketFlow.SERVERBOUND.ordinal() : PacketFlow.CLIENTBOUND.ordinal();
            for (int protocolOrdinal : protocols) {
                result.add(new Channel(id, protocolOrdinal, version, flowOrdinal, optional));
            }
        }
        if (!result.isEmpty()) {
            LOG.info("Loaded " + result.size() + " channels (cache or built-in catalog)");
        }
        return result;
    }

    private static JsonObject readCache() {
        if (!Files.exists(CHANNEL_CACHE)) {
            // First run: use the generated compatibility catalog bundled with Carbon.
            // The user-visible cache file is created from neoforge:network after success.
            try (var in = FiberHandshakeBootstrap.class.getResourceAsStream(
                    "/fiber-neoforge-channels.default.json")) {
                if (in != null) {
                    return JsonParser.parseString(
                            new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                }
            } catch (Exception e) {
                LOG.warn("Could not read bundled channel catalog: " + e.getMessage());
            }
            return new JsonObject();
        }
        try {
            return JsonParser.parseString(Files.readString(CHANNEL_CACHE)).getAsJsonObject();
        } catch (Exception e) {
            LOG.warn("Could not read " + CHANNEL_CACHE + ": " + e.getMessage());
            return new JsonObject();
        }
    }

    private static void saveCache(JsonObject root) {
        try {
            Files.writeString(CHANNEL_CACHE, GSON.toJson(root) + "\n");
        } catch (Exception e) {
            LOG.warn("Could not save " + CHANNEL_CACHE + ": " + e.getMessage());
        }
    }

    private static JsonArray cacheChannels(JsonObject root) {
        root.addProperty("advertiseBuiltins", true);
        JsonArray channels = root.has("channels") && root.get("channels").isJsonArray()
                ? root.getAsJsonArray("channels") : new JsonArray();
        root.add("channels", channels);
        return channels;
    }

    private static JsonObject findEntry(JsonArray channels, String id, String protocol) {
        for (var element : channels) {
            if (!element.isJsonObject()) continue;
            JsonObject candidate = element.getAsJsonObject();
            if (id.equals(string(candidate, "id", ""))
                    && protocol.equals(string(candidate, "protocol", "BOTH"))) {
                return candidate;
            }
        }
        return null;
    }

    private static boolean differs(JsonObject entry, Failure failure) {
        if (failure.version() != null && !failure.version().isEmpty()
                && !failure.version().equals(string(entry, "version", ""))) return true;
        return failure.flow() != null && !failure.flow().equals(string(entry, "flow", "NONE"));
    }

    /**
     * NeoForge negotiates CONFIGURATION before PLAY and only reports the first
     * failing protocol. Fill CONFIGURATION first, then PLAY, and afterwards
     * correct whichever cached entry no longer matches the server's answer.
     */
    private static String protocolForFailure(Failure failure, JsonArray channels) {
        JsonObject configuration = findEntry(channels, failure.id(), "CONFIGURATION");
        JsonObject play = findEntry(channels, failure.id(), "PLAY");
        if (configuration == null) return "CONFIGURATION";
        if (play == null) return "PLAY";
        if (differs(configuration, failure)) return "CONFIGURATION";
        if (differs(play, failure)) return "PLAY";
        return "CONFIGURATION";
    }

    /** Parse the server's own negotiation failure into the exact version/flow it wants. */
    private static List<Failure> parseFailures(byte[] body) {
        List<Failure> failures = new ArrayList<>();
        try {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(body));
            int count = buffer.readVarInt();
            for (int i = 0; i < count; i++) {
                String id = buffer.readUtf();
                String reason = String.valueOf(buffer.readNbt());
                LOG.info("Failure " + id + ": " + reason);
                boolean missing = MISSING_ON_CLIENT.matcher(reason).find();
                String version = null;
                Matcher versionMatcher = VERSION_MISMATCH.matcher(reason);
                if (versionMatcher.find()) {
                    String clientVersion = versionMatcher.group(1);
                    String serverVersion = versionMatcher.group(2);
                    // The client starts with an empty version. If both sides declare one,
                    // the translation's second argument is the server's requested version.
                    version = !clientVersion.isEmpty() && !serverVersion.isEmpty()
                            ? serverVersion
                            : !clientVersion.isEmpty() ? clientVersion : serverVersion;
                    if (version.isEmpty()) version = null;
                }
                String flow = null;
                Matcher flowMissing = FLOW_CLIENT_MISSING.matcher(reason);
                Matcher flowMismatch = FLOW_CLIENT_MISMATCH.matcher(reason);
                Matcher serverFlowMissing = FLOW_SERVER_MISSING.matcher(reason);
                Matcher serverFlowMismatch = FLOW_SERVER_MISMATCH.matcher(reason);
                if (flowMissing.find()) {
                    // Server declares a flow; the client must declare the same one.
                    flow = flowMissing.group(1);
                } else if (flowMismatch.find()) {
                    // group(1) is the server flow, group(2) the client's wrong value.
                    flow = flowMismatch.group(1);
                } else if (serverFlowMissing.find()) {
                    // Server has no flow; advertising one on the client breaks negotiation.
                    flow = "NONE";
                } else if (serverFlowMismatch.find()) {
                    // group(2) is the server flow the client must copy.
                    flow = serverFlowMismatch.group(2);
                }
                failures.add(new Failure(id, version, flow, missing));
            }
        } catch (Exception e) {
            LOG.warn("Could not parse setup-failed payload: " + e.getMessage());
        }
        return failures;
    }

    /** Merge newly learned requirements into the shared cache. Returns true if it changed. */
    private static boolean learnFromFailures(byte[] body) {
        List<Failure> failures = parseFailures(body);
        if (failures.isEmpty()) return false;

        JsonObject root = readCache();
        JsonArray channels = cacheChannels(root);
        boolean changed = false;
        for (Failure failure : failures) {
            ensureCodec(failure.id());
            // "missing" failures contain no version or flow. Writing an empty
            // placeholder cannot satisfy the server and poisons the shared cache.
            if (failure.missing()) continue;
            if (failure.version() == null && failure.flow() == null) continue;
            String protocol = protocolForFailure(failure, channels);
            JsonObject entry = findEntry(channels, failure.id(), protocol);
            if (entry == null) {
                entry = new JsonObject();
                entry.addProperty("id", failure.id());
                entry.addProperty("protocol", protocol);
                entry.addProperty("version", failure.version() == null ? "" : failure.version());
                entry.addProperty("flow", failure.flow() == null ? "NONE" : failure.flow());
                entry.addProperty("optional", true);
                channels.add(entry);
                changed = true;
                continue;
            }
            if (failure.missing()) continue;
            if (failure.version() != null && !failure.version().isEmpty()
                    && !failure.version().equals(string(entry, "version", ""))) {
                entry.addProperty("version", failure.version());
                changed = true;
            }
            if (failure.flow() != null && !failure.flow().equals(string(entry, "flow", "NONE"))) {
                entry.addProperty("flow", failure.flow());
                changed = true;
            }
        }

        if (changed) {
            saveCache(root);
            LOG.info("Learned " + failures.size() + " channel requirements; saved " + CHANNEL_CACHE);
        }
        return changed;
    }

    /** Save the authoritative per-protocol channel versions after a successful negotiation. */
    private static void learnFromNegotiatedNetwork(byte[] body) {
        reconnectAttempts = 0;
        try {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(body));
            int protocolCount = buffer.readVarInt();
            JsonObject root = readCache();
            JsonArray channels = cacheChannels(root);
            boolean changed = false;
            for (int i = 0; i < protocolCount; i++) {
                int ordinal = buffer.readVarInt();
                String protocol = protocolName(ordinal);
                int channelCount = buffer.readVarInt();
                for (int j = 0; j < channelCount; j++) {
                    String id = buffer.readUtf();
                    // NetworkPayloadSetup is a map<ResourceLocation, NetworkChannel>,
                    // and NetworkChannel itself encodes its id before its version.
                    String channelId = buffer.readUtf();
                    String version = buffer.readUtf();
                    if (!id.equals(channelId)) {
                        LOG.warn("Ignoring mismatched negotiated channel " + id + " / " + channelId);
                        continue;
                    }
                    if (protocol == null) continue;
                    ensureCodec(id);
                    JsonObject entry = findEntry(channels, id, protocol);
                    if (entry == null) {
                        entry = new JsonObject();
                        entry.addProperty("id", id);
                        entry.addProperty("protocol", protocol);
                        entry.addProperty("version", version);
                        entry.addProperty("flow", "NONE");
                        entry.addProperty("optional", true);
                        channels.add(entry);
                        changed = true;
                    } else if (!version.equals(string(entry, "version", ""))) {
                        entry.addProperty("version", version);
                        changed = true;
                    }
                }
            }
            if (changed) {
                saveCache(root);
                LOG.info("Saved authoritative channel versions from neoforge:network");
            }
        } catch (Exception e) {
            LOG.warn("Could not read negotiated network payload: " + e.getMessage());
        }
    }

    private static String protocolName(int ordinal) {
        if (ordinal == ConnectionProtocol.CONFIGURATION.ordinal()) return "CONFIGURATION";
        if (ordinal == ConnectionProtocol.PLAY.ordinal()) return "PLAY";
        return null;
    }

    private static String string(JsonObject object, String key, String fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive()
                ? object.get(key).getAsString() : fallback;
    }

    /** Reconnect so the newly learned channel list is used in the next negotiation. */
    private static void reconnect() {
        if (reconnectAttempts >= MAX_AUTO_RECONNECTS) {
            LOG.warn("Skipping reconnect after " + reconnectAttempts + " learning attempts");
            return;
        }
        reconnectAttempts++;
        loader = Loader.UNKNOWN;
        LOG.info("Reconnecting with learned channels (" + reconnectAttempts + "/" + MAX_AUTO_RECONNECTS + ")");
        scheduleReconnect(0L);
    }

    private static void scheduleReconnect(long delayMillis) {
        if (!RECONNECT_SCHEDULED.compareAndSet(false, true)) return;
        Minecraft client = Minecraft.getInstance();
        ServerData server = client.getCurrentServer();
        if (server == null || server.ip == null) {
            // During CONFIGURATION getCurrentServer() is still null for quick-play.
            String target = System.getProperty("carbon.fiber.quickPlayTarget", "");
            if (target.isBlank()) {
                LOG.warn("Cannot reconnect: current server is unknown");
                RECONNECT_SCHEDULED.set(false);
                return;
            }
            server = new ServerData("Carbon", target, ServerData.Type.OTHER);
        }
        ServerData finalServer = server;
        Runnable connect = () -> {
            RECONNECT_SCHEDULED.set(false);
            ConnectScreen.startConnecting(
                    new TitleScreen(), client, ServerAddress.parseString(finalServer.ip), finalServer, false, null);
        };
        if (delayMillis <= 0) {
            client.execute(connect);
            return;
        }
        Thread retry = new Thread(() -> {
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            client.execute(connect);
        }, "Fiber reconnect");
        retry.setDaemon(true);
        retry.start();
    }

    private static String preview(byte[] body) {
        String text = new String(body, StandardCharsets.UTF_8).replace('\0', ' ');
        return text.length() > 500 ? text.substring(0, 500) + "..." : text;
    }

    private static void writeVarInt(DataOutputStream out, int value) throws IOException {
        int remaining = value;
        do {
            int next = remaining & 0x7F;
            remaining >>>= 7;
            out.write(next | (remaining == 0 ? 0 : 0x80));
        } while (remaining != 0);
    }

    private static void writeUtf(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.write(bytes);
    }
}
