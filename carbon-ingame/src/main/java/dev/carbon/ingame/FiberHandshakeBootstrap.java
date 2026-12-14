package dev.carbon.ingame;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.mojang.brigadier.tree.RootCommandNode;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.carbon.api.CarbonLogger;
import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.core.RegistryAccess;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.RegistryFriendlyByteBuf;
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
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;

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
    /** Ad-hoc channels the server told us it listens to on minecraft:custom_payload. */
    private static final Set<String> SERVER_REGISTER_CHANNELS =
            java.util.Collections.synchronizedSet(new LinkedHashSet<>());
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
            new Channel("badpackets:channel_sync", 1, "1", null, true),
            // Framework's own configuration task sends these payloads and finishes
            // the task immediately. They must be negotiated or the server throws
            // "Payload framework:configuration/config_data may not be sent".
            new Channel("framework:configuration/config_data", 4, "1", PacketFlow.CLIENTBOUND.ordinal(), true),
            new Channel("framework:configuration/synced_entity_data", 4, "1", PacketFlow.CLIENTBOUND.ordinal(), true),
            new Channel("framework:configuration/ack", 4, "1", PacketFlow.SERVERBOUND.ordinal(), true),
            new Channel("framework:play/update_entity_data", 1, "1", PacketFlow.CLIENTBOUND.ordinal(), true),
            new Channel("framework:play/sync_config_data", 1, "1", PacketFlow.CLIENTBOUND.ordinal(), true)
    },
            // Built-in compatibility catalog for common server libraries. "Missing"
            // failures do not carry version/flow values, so these known shapes let
            // negotiation complete; authoritative values are cached from neoforge:network.
            known("backpacked:play/sync_backpacks", "1", PacketFlow.CLIENTBOUND),
            known("glitchcore:sync_config", "glitchcore", null),
            known("rechiseled:main", "1", null),
            known("owo:handshake", "1.0.0", null),
            known("owo:handshake_off", "1.0.0", PacketFlow.CLIENTBOUND),
            known("backpacked:play/ack", "1", PacketFlow.SERVERBOUND),
            // Channels observed on public NeoForge servers that do not publish
            // version/flow in a missing-channel failure. Empty values are safe
            // for mods that negotiate with no version or flow; a mismatch failure
            // teaches Fiber the exact values.
            known("enderstorage:network", "", null),
            known("trashcans:main", "", null),
            known("mekanism:batch_security", "", null),
            known("itemcollectors:main", "", null),
            known("wirelesschargers:main", "", null),
            known("simplemagnets:main", "", null)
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

    private static int channelScore(Channel channel) {
        return (channel.flow() == null ? 0 : 2) + (channel.version().isBlank() ? 0 : 1);
    }

    /** Known flow for a bundled channel, used when caching negotiated versions. */
    private static String knownFlow(String id, String protocol) {
        for (Channel channel : BUILT_IN) {
            if (channel.id().equals(id) && protocol.equals(protocolName(channel.protocol()))
                    && channel.flow() != null) {
                return channel.flow() == PacketFlow.CLIENTBOUND.ordinal() ? "CLIENTBOUND" : "SERVERBOUND";
            }
        }
        return "NONE";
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
                "backpacked:play/ack",
                "framework:configuration/config_data",
                "framework:configuration/synced_entity_data",
                "framework:configuration/ack",
                "framework:play/update_entity_data",
                "framework:play/sync_config_data")) {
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
     * Modded servers send recipes whose ingredient/item ids do not exist on a
     * vanilla client, so the vanilla decoder disconnects before Fiber can help.
     * On a modded connection consume the packet body and install an empty recipe
     * list; vanilla connections keep the original codec.
     */
    public static StreamCodec<RegistryFriendlyByteBuf, ClientboundUpdateRecipesPacket>
            installRecipeCodec(StreamCodec<RegistryFriendlyByteBuf, ClientboundUpdateRecipesPacket> original) {
        return new StreamCodec<>() {
            @Override
            public void encode(RegistryFriendlyByteBuf buffer, ClientboundUpdateRecipesPacket packet) {
                original.encode(buffer, packet);
            }

            @Override
            public ClientboundUpdateRecipesPacket decode(RegistryFriendlyByteBuf buffer) {
                if (loader == Loader.UNKNOWN) return original.decode(buffer);
                int count = buffer.readVarInt();
                LOG.info("Discarding " + count + " server recipes unsupported by this client");
                buffer.skipBytes(buffer.readableBytes());
                return new ClientboundUpdateRecipesPacket(List.of());
            }
        };
    }

    /**
     * Modded servers register extra command nodes, so a vanilla command-tree
     * decoder leaves trailing bytes and disconnects. Install an empty tree for
     * modded connections while leaving vanilla servers unchanged.
     */
    public static StreamCodec<FriendlyByteBuf, ClientboundCommandsPacket>
            installCommandCodec(StreamCodec<FriendlyByteBuf, ClientboundCommandsPacket> original) {
        return new StreamCodec<>() {
            @Override
            public void encode(FriendlyByteBuf buffer, ClientboundCommandsPacket packet) {
                original.encode(buffer, packet);
            }

            @Override
            public ClientboundCommandsPacket decode(FriendlyByteBuf buffer) {
                if (loader == Loader.UNKNOWN) return original.decode(buffer);
                buffer.skipBytes(buffer.readableBytes());
                LOG.info("Discarding server command tree unsupported by this client");
                return new ClientboundCommandsPacket(new RootCommandNode<>());
            }
        };
    }

    /**
     * Modded servers publish registry values that reference mod ids the vanilla
     * client cannot resolve. Vanilla treats those parse errors as fatal during
     * CONFIGURATION, before Fiber can reach PLAY. On a detected modded
     * connection, clear the error map so the already-loaded vanilla entries are
     * used and the unsupported mod entries are simply ignored. Vanilla
     * connections keep the strict behavior.
     */
    public static void sanitizeRegistryErrors(Map<?, ?> errors) {
        if (loader != Loader.UNKNOWN && !errors.isEmpty()) {
            LOG.info("Ignoring " + errors.size()
                    + " modded registry entries unsupported by this client");
            errors.clear();
        }
    }

    /**
     * Modded servers also publish tags for registries the vanilla client does
     * not have. Applying them calls RegistryAccess.registryOrThrow and kills the
     * connection, so drop those tag groups on modded connections only.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void sanitizeTags(Map<?, ?> tags, RegistryAccess access) {
        if (loader == Loader.UNKNOWN) return;
        int before = tags.size();
        tags.keySet().removeIf(key -> access.registry((ResourceKey) key).isEmpty());
        int removed = before - tags.size();
        if (removed > 0) {
            LOG.info("Ignoring " + removed + " modded tag registry groups unsupported by this client");
        }
    }

    /**
     * Bad Packets sends a sentinel ping alongside its channel-sync payload. Its
     * server handler finishes the configuration task when the client returns a
     * vanilla pong with that id, which is also the vanilla-client compatibility
     * path. We therefore let the vanilla pong through and do not echo the
     * channel-sync payload; doing both would finish the task twice.
     *
     * Fabric API uses the same trick, but its register reply is what continues
     * CONFIGURATION, so there the vanilla pong must stay suppressed.
     */
    public static boolean shouldIgnorePing(ClientboundPingPacket packet) {
        return packet.getId() == FABRIC_PING_SENTINEL;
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
        SERVER_REGISTER_CHANNELS.clear();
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
        if (id.equals("minecraft:register")) {
            for (String channel : splitChannels(fiber.body())) SERVER_REGISTER_CHANNELS.add(channel);
        }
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
                // Bad Packets' server finishes CallbackTask on either the vanilla
                // pong for its sentinel ping or an echo of this payload. We let the
                // vanilla pong do it, so only re-register the channel here; echoing
                // too would finish the task a second time during another mod's task.
                case "badpackets:channel_sync" -> {
                    if (fiber.body().length > 0 && fiber.body()[0] == 1) {
                        send(listener, "minecraft:register",
                                "badpackets:channel_sync\0".getBytes(StandardCharsets.UTF_8));
                    }
                }
                // Framework finishes its configuration task on the server immediately
                // after sending this payload. An /ack reply is unnecessary and can be
                // rejected as unexpected, so just consume the payload.
                case "backpacked:play/sync_backpacks" -> LOG.info("Consumed Backpacked configuration sync");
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
        // The cache can contain a flow-less duplicate of a built-in channel. NeoForge
        // negotiates every duplicate separately and rejects the one without a flow,
        // so collapse to one component per id/protocol and keep the most specific.
        Map<String, Channel> merged = new LinkedHashMap<>();
        List<Channel> candidates = new ArrayList<>(List.of(BUILT_IN));
        candidates.addAll(cachedChannels());
        for (Channel channel : candidates) {
            String key = channel.id() + "|" + channel.protocol();
            Channel existing = merged.get(key);
            if (existing == null || channelScore(channel) > channelScore(existing)) {
                merged.put(key, channel);
            }
        }
        List<Channel> channels = new ArrayList<>(merged.values());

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
        // NeoForge caps ad-hoc channels at 2048 by default. Advertising the whole
        // learned catalog here would trip that limit; only echo what the server
        // actually registered, plus the handshake channels Fiber answers.
        synchronized (SERVER_REGISTER_CHANNELS) {
            ids.addAll(SERVER_REGISTER_CHANNELS);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (String id : ids) {
            bytes.writeBytes(id.getBytes(StandardCharsets.UTF_8));
            bytes.write(0);
        }
        byte[] body = bytes.toByteArray();
        LOG.info("Sent minecraft:register with " + ids.size() + " channels");
        return body;
    }

    /** Parse Dinnerbone-style NUL-delimited channel names from a register payload. */
    private static List<String> splitChannels(byte[] body) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (byte value : body) {
            char c = (char) (value & 0xFF);
            if (c == '\0') {
                if (!current.isEmpty()) result.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        if (!current.isEmpty()) result.add(current.toString());
        return result;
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
            if (failure.missing()) {
                // The failure payload only carries an id here. NeoForge negotiates
                // CONFIGURATION and PLAY separately, so advertise an empty optional
                // component in both. Servers with no version/flow accept it directly;
                // servers that require either report it on the next reconnect and
                // Fiber learns the exact value then. Extra optional channels are
                // dropped harmlessly by servers that do not have them.
                for (String protocol : List.of("CONFIGURATION", "PLAY")) {
                    if (findEntry(channels, failure.id(), protocol) != null) continue;
                    JsonObject entry = new JsonObject();
                    entry.addProperty("id", failure.id());
                    entry.addProperty("protocol", protocol);
                    entry.addProperty("version", "");
                    entry.addProperty("flow", "NONE");
                    entry.addProperty("optional", true);
                    channels.add(entry);
                    changed = true;
                }
                continue;
            }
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
            int learned = 0;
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
                    learned++;
                    JsonObject entry = findEntry(channels, id, protocol);
                    if (entry == null) {
                        entry = new JsonObject();
                        entry.addProperty("id", id);
                        entry.addProperty("protocol", protocol);
                        entry.addProperty("version", version);
                        entry.addProperty("flow", knownFlow(id, protocol));
                        entry.addProperty("optional", true);
                        channels.add(entry);
                        changed = true;
                    } else if (!version.equals(string(entry, "version", ""))) {
                        entry.addProperty("version", version);
                        changed = true;
                    }
                }
            }
            if (learned > 0) {
                // Save even when every version already matched the bundled
                // catalogue. The discovery join relies on the cache file and
                // this marker to know that the full channel list arrived.
                saveCache(root);
                LOG.info("Saved authoritative channel versions from neoforge:network ("
                        + learned + " entries" + (changed ? ", updated" : "") + ")");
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
        // Wait for the old connection to finish disconnecting. An immediate
        // reconnect races with the disconnect handler and Minecraft rejects the
        // second ConnectScreen with "Attempt to connect while already connecting".
        scheduleReconnect(5_000L);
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
